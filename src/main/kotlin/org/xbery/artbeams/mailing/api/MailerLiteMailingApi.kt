package org.xbery.artbeams.mailing.api

import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatusCode
import org.springframework.stereotype.Service
import org.springframework.web.client.HttpStatusCodeException
import org.springframework.web.client.RestTemplate
import org.xbery.artbeams.common.api.AbstractJsonApi
import org.xbery.artbeams.common.tasks.service.BackgroundTaskErrors
import org.xbery.artbeams.mailing.api.dto.MailerLiteSubscriberFields
import org.xbery.artbeams.mailing.api.dto.MailerLiteSubscriptionRequest
import org.xbery.artbeams.mailing.api.dto.MailerLiteSubscriptionResponse

/**
 * Mailing implemented using MailerLite API.
 *
 * @author Radek Beran
 */
@Service
class MailerLiteMailingApi(
    @Qualifier(MailingApiConfig.FEATURE_NAME)
    restTemplate: RestTemplate,
    private val mailingApiConfig: MailingApiConfig
) : AbstractJsonApi(MailingApiConfig.FEATURE_NAME, restTemplate),
    MailingApi {

    // NOTE: Reaction on Unsubscribe from MailerLite subscription group
    // is supported by MailerLiteWebhookController.
    // MailerLite subscription groups are authoritative source of truth
    // what subscribers are really confirmed/active, because user can unsubscribe
    // via their links.

    override fun subscribeToGroup(email: String, name: String?, subscriberGroupId: String, ipAddress: String?): MailerLiteSubscriptionResponse {
        // NOTE: More robust subscription is implemented by [#resubscribeToGroup],
        // so even if the subscriber already exists in MailerLite,
        // email workflow is triggered.
        // This method is used for specific use cases where we want to subscribe
        // without triggering automation workflows (e.g., after payment confirmation).

        // See https://developers.mailerlite.com/docs/subscribers.html#create-upsert-subscriber
        return sendSubscription(createSubscription(email, name, subscriberGroupId, ipAddress))
    }

    override fun subscribeWithConfirmedConsent(email: String, subscriberGroupId: String, ipAddress: String?): ConfirmedSubscriptionResult {
        val subscription = createSubscription(email, null, subscriberGroupId, ipAddress)
        val status = try {
            sendSubscription(subscription).data.status
        } catch (ex: HttpStatusCodeException) {
            // Reason: MailerLite answers 422 for addresses that are not active, but also for wrong data.
            if (ex.statusCode.value() != UNPROCESSABLE_CONTENT) throw ex
            val status = fetchStatus(email)
            // Reason: a parallel request (a double click) could activate the address after our first call.
            if (status in ACTIVE_STATUSES) sendSubscription(subscription).data.status else status
        }
        if (status in ACTIVE_STATUSES) return ConfirmedSubscriptionResult.SUBSCRIBED
        if (status == STATUS_UNSUBSCRIBED) {
            val newStatus = sendSubscription(subscription.copy(resubscribe = true)).data.status
            if (newStatus in ACTIVE_STATUSES) return ConfirmedSubscriptionResult.RESUBSCRIBED
        }
        logger.warn("Address with confirmed consent was not subscribed to group $subscriberGroupId, its status is $status")
        return ConfirmedSubscriptionResult.REFUSED
    }

    private fun createSubscription(email: String, name: String?, subscriberGroupId: String, ipAddress: String?) =
        MailerLiteSubscriptionRequest(email, MailerLiteSubscriberFields(name, null), listOf(subscriberGroupId), ipAddress)

    private fun sendSubscription(subscription: MailerLiteSubscriptionRequest): MailerLiteSubscriptionResponse =
        exchangeData(
            HttpMethod.POST,
            "${mailingApiConfig.baseUrl}/api/subscribers",
            mapOf(),
            subscription,
            MailerLiteSubscriptionResponse::class.java
        )

    private fun fetchStatus(email: String): String? = exchangeData(
        HttpMethod.GET,
        "${mailingApiConfig.baseUrl}/api/subscribers/{email}",
        mapOf("email" to email),
        null,
        MailerLiteSubscriptionResponse::class.java
    ).data.status

    override fun isSubscribedToGroup(email: String, subscriberGroupId: String): Boolean {
        // TBD RBe: Test this method
        // See https://developers.mailerlite.com/docs/subscribers.html#fetch-a-subscriber
        val url = mailingApiConfig.baseUrl + "/api/subscribers/" + email
        val params = mapOf<String, String>()
        val response = exchangeEntity(HttpMethod.GET, url, params, createRequestEntity(null))
        return response.statusCode == HttpStatusCode.valueOf(200)
    }

    override fun removeFromGroup(email: String, subscriberGroupId: String): Boolean {
        // See developers.mailerlite.com/docs/groups.html#unassign-subscriber-from-a-group
        val url = mailingApiConfig.baseUrl + "/api/subscribers/" + email + "/groups/" + subscriberGroupId
        val params = mapOf<String, String>()
        return try {
            val response = exchangeEntity(HttpMethod.DELETE, url, params, createRequestEntity(null))
            response.statusCode == HttpStatusCode.valueOf(200) || response.statusCode == HttpStatusCode.valueOf(204)
        } catch (e: Exception) {
            logger.warn("Failed to remove subscriber from group $subscriberGroupId: ${BackgroundTaskErrors.describe(e)}")
            false
        }
    }

    override fun deleteSubscriber(email: String): Boolean = try {
        // See https://developers.mailerlite.com/docs/subscribers.html#fetch-a-subscriber
        val fetchUrl = mailingApiConfig.baseUrl + "/api/subscribers/" + email
        val subscriber = exchangeEntity(
            HttpMethod.GET,
            fetchUrl,
            mapOf(),
            createRequestEntity(null),
            MailerLiteSubscriptionResponse::class.java
        )
        // See https://developers.mailerlite.com/docs/subscribers.html#delete-a-subscriber
        val deleteUrl = mailingApiConfig.baseUrl + "/api/subscribers/" + subscriber.data.id
        val response = exchangeEntity(HttpMethod.DELETE, deleteUrl, mapOf(), createRequestEntity(null))
        response.statusCode == HttpStatusCode.valueOf(200) || response.statusCode == HttpStatusCode.valueOf(204)
    } catch (e: Exception) {
        logger.warn("Failed to delete subscriber from MailerLite: ${BackgroundTaskErrors.describe(e)}")
        false
    }

    override fun resubscribeToGroup(email: String, name: String, subscriberGroupId: String, ipAddress: String?): MailerLiteSubscriptionResponse {
        // First, try to remove subscriber from group (if already subscribed)
        // This ensures automation workflow will be triggered when we re-add them
        try {
            removeFromGroup(email, subscriberGroupId)
            // Small delay to ensure MailerLite processes the removal
            Thread.sleep(500)
        } catch (e: Exception) {
            logger.debug("Subscriber was not in group $subscriberGroupId or removal failed, proceeding: ${BackgroundTaskErrors.describe(e)}")
        }

        // Now subscribe (or re-subscribe) to the group, which triggers automation workflow
        return subscribeToGroup(email, name, subscriberGroupId, ipAddress)
    }

    override fun appendHeaders(headers: HttpHeaders) {
        super.appendHeaders(headers)
        headers.setBearerAuth(mailingApiConfig.token)
    }

    private companion object {
        const val UNPROCESSABLE_CONTENT = 422
        const val STATUS_UNSUBSCRIBED = "unsubscribed"

        /** Null means an answer without a status, the subscription itself was accepted. */
        val ACTIVE_STATUSES = setOf("active", "unconfirmed", null)
    }
}
