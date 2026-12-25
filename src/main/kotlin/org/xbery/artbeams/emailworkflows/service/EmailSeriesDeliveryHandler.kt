package org.xbery.artbeams.emailworkflows.service

import org.springframework.stereotype.Service
import org.xbery.artbeams.common.tasks.domain.BackgroundTask
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskKind
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskLink
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskResult
import org.xbery.artbeams.common.tasks.service.BackgroundTaskFailure
import org.xbery.artbeams.common.tasks.service.BackgroundTaskHandler
import org.xbery.artbeams.common.web.WebLinkBuilder
import org.xbery.artbeams.consents.domain.ConsentType
import org.xbery.artbeams.consents.service.ConsentService
import org.xbery.artbeams.emailtemplates.service.EmailTemplateMailer
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesTasks
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflow
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowConsentBasis
import org.xbery.artbeams.emailworkflows.domain.PendingEmailWorkflowDelivery
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowDeliveryRepository
import org.xbery.artbeams.systemevents.domain.SystemEventType
import org.xbery.artbeams.systemevents.service.SystemEventLogService
import java.time.Clock

/** Sends one planned e-mail of an e-mail series. */
@Service
class EmailSeriesDeliveryHandler(
    private val deliveries: EmailWorkflowDeliveryRepository,
    private val mailer: EmailTemplateMailer,
    private val consents: ConsentService,
    private val webLinkBuilder: WebLinkBuilder,
    private val failureSummary: EmailSeriesFailureSummaryScheduler,
    private val systemEventLogService: SystemEventLogService,
    private val clock: Clock
) : BackgroundTaskHandler {
    override val kinds: Set<BackgroundTaskKind> = setOf(EmailSeriesTasks.DELIVERY)

    override fun execute(task: BackgroundTask): BackgroundTaskResult {
        // Reason: the state is read at each attempt, the recipient could unsubscribe or an attempt before a crash could send the e-mail.
        val delivery = deliveries.findPending(task.key)
            ?: return if (deliveries.isSent(task.key)) BackgroundTaskResult.Done else BackgroundTaskResult.Cancelled("Delivery was cancelled")
        val recipient = recipientAddress(delivery) ?: return cancel(delivery, "Recipient has no e-mail address")
        if (delivery.consentBasis == EmailWorkflowConsentBasis.NEWS && !hasNewsConsent(delivery)) {
            return cancel(delivery, "Recipient has no valid NEWS consent")
        }
        val nextWindow = delivery.sendTime?.let { sendTime ->
            EmailWorkflowSchedule.nextSendWindowStart(clock.instant(), sendTime, delivery.timeZone ?: EmailWorkflow.DEFAULT_TIME_ZONE)
        }
        // Reason: a late delivery (downtime, retry delay) must not reach the recipient at night.
        if (nextWindow != null) return BackgroundTaskResult.NotNow(nextWindow)

        send(delivery, recipient)
        deliveries.markSent(delivery.id, clock.instant())
        return BackgroundTaskResult.Done
    }

    override fun onGivenUp(task: BackgroundTask) {
        failureSummary.schedule(requireNotNull(task.finishedAt))
    }

    override fun onFailedAttempt(failure: BackgroundTaskFailure) {
        // Reason: the mail sender logs each failure of Mailgun itself.
        if (failure.nextAttemptAt != null) return
        systemEventLogService.logError(
            ctx = null,
            eventType = SystemEventType.EMAIL_SEND_FAILED,
            message = "E-mail of a series was not sent, no more automatic attempts (attempts: ${failure.task.attempts})",
            throwable = failure.error,
            entityType = "SERIES_DELIVERY",
            entityId = failure.task.key,
            details = failure.reason
        )
    }

    override fun onCancelledByAdmin(task: BackgroundTask) {
        deliveries.cancel(task.key, requireNotNull(task.finishedAt), task.lastError.orEmpty())
    }

    override fun adminLinks(tasks: List<BackgroundTask>): Map<String, List<BackgroundTaskLink>> {
        val origins = deliveries.findOrigins(tasks.map { it.key })
        return tasks.associate { task ->
            task.id to origins[task.key]
                ?.let { origin ->
                    listOf(
                        BackgroundTaskLink(
                            "${origin.workflowName}: ${origin.templateKey}",
                            "/admin/email-workflows#workflow-${origin.workflowId}"
                        ),
                        BackgroundTaskLink("Customer", "/admin/users/${origin.userId}/edit")
                    )
                }.orEmpty()
        }
    }

    private fun send(delivery: PendingEmailWorkflowDelivery, recipient: String) {
        val unsubscribeUrl = webLinkBuilder.buildWebLink(EmailSeriesMessage.unsubscribePath(delivery.unsubscribeToken), emptyMap())
        val template = mailer.requireTemplate(delivery.templateKey)
        val email = mailer.render(
            template,
            templateVariables(delivery, recipient, unsubscribeUrl),
            EmailSeriesMessage.withUnsubscribeFooter(template.bodyHtml)
        )
        mailer.send(recipient, email, EmailSeriesMessage.unsubscribeHeaders(unsubscribeUrl))
    }

    private fun cancel(delivery: PendingEmailWorkflowDelivery, reason: String): BackgroundTaskResult {
        deliveries.cancel(delivery.id, clock.instant(), reason)
        return BackgroundTaskResult.Cancelled(reason)
    }

    // Reason: a purchase is the legal basis of PURCHASE runs (soft opt-in); the unsubscribe link stops them.
    private fun hasNewsConsent(delivery: PendingEmailWorkflowDelivery): Boolean =
        delivery.recipientLogin != null && consents.hasValidConsent(delivery.recipientLogin, ConsentType.NEWS)

    companion object {
        /**
         * Users registered by a product subscription or order have the e-mail address only in their login
         * (the e-mail column is empty), so the login is used when it is an e-mail address.
         */
        fun recipientAddress(delivery: PendingEmailWorkflowDelivery): String? =
            delivery.recipientEmail?.trim()?.takeIf { it.isNotEmpty() }
                ?: delivery.recipientLogin?.trim()?.takeIf { it.contains('@') }

        fun templateVariables(delivery: PendingEmailWorkflowDelivery, recipient: String, unsubscribeUrl: String): Map<String, String> =
            mapOf(
                "firstName" to delivery.firstName,
                "lastName" to delivery.lastName,
                "fullName" to listOf(delivery.firstName, delivery.lastName).filter { it.isNotBlank() }.joinToString(" "),
                "email" to recipient,
                "productTitle" to delivery.productTitle,
                EmailSeriesMessage.UNSUBSCRIBE_URL_VARIABLE to unsubscribeUrl
            )
    }
}
