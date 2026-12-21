package org.xbery.artbeams.payments.comgate

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.payments.comgate.api.ComgateApiClient
import org.xbery.artbeams.payments.comgate.api.ComgateCreatePaymentRequest
import org.xbery.artbeams.payments.comgate.api.ComgateLimits
import org.xbery.artbeams.payments.comgate.api.ComgatePushNotification
import org.xbery.artbeams.payments.comgate.api.ComgateRefundRequest
import org.xbery.artbeams.payments.comgate.config.ComgateConfig
import org.xbery.artbeams.payments.domain.MinorUnitAmount
import org.xbery.artbeams.payments.domain.PaymentProvider
import org.xbery.artbeams.payments.gateway.CreatePaymentRequest
import org.xbery.artbeams.payments.gateway.CreatedPayment
import org.xbery.artbeams.payments.gateway.IncomingNotification
import org.xbery.artbeams.payments.gateway.NotificationReference
import org.xbery.artbeams.payments.gateway.PaymentGateway
import org.xbery.artbeams.payments.gateway.PaymentGatewayAuthenticationException
import org.xbery.artbeams.payments.gateway.PaymentGatewayException
import org.xbery.artbeams.payments.gateway.PaymentNotificationFormatException
import org.xbery.artbeams.payments.gateway.ProviderPaymentState
import org.xbery.artbeams.payments.gateway.RefundPaymentRequest
import tools.jackson.databind.ObjectMapper
import java.net.URLDecoder
import java.security.MessageDigest

/**
 * Comgate implementation of [PaymentGateway] using REST API v2.0 and push notifications.
 *
 * Docs: https://apidoc.comgate.cz/en/api/rest/ , https://apidoc.comgate.cz/en/push-notifikace
 *
 * @author Radek Beran
 */
@Component
class ComgateGateway(
    private val config: ComgateConfig,
    private val apiClient: ComgateApiClient,
    private val objectMapper: ObjectMapper
) : PaymentGateway {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override val provider: PaymentProvider = PaymentProvider.COMGATE

    override fun isEnabled(): Boolean = config.isEnabled()

    override fun supportedMethods(): List<PaymentMethod> = config
        .methodNames()
        .mapNotNull { name ->
            val method = PaymentMethod.entries.find { it.name == name }
            if (method == null || method !in ComgateMappings.SUPPORTED_METHODS) {
                logger.error("Payment method '$name' in ${ComgateConfig.METHODS_KEY} is not supported by Comgate, ignoring it")
                null
            } else {
                method
            }
        }.distinct()

    /**
     * Creates a payment by Comgate "create" method.
     * Docs: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-create
     */
    override fun createPayment(request: CreatePaymentRequest): CreatedPayment {
        val amount = request.amount
        if (!ComgateLimits.isPriceAllowed(amount.value, amount.currency)) {
            throw PaymentGatewayException(provider, "PRICE_RANGE", "Price $amount is outside of Comgate limits", retryable = false)
        }
        val test = config.isTest()
        val comgateRequest = ComgateCreatePaymentRequest(
            test = test,
            country = request.country,
            price = amount.value.toInt(),
            curr = amount.currency,
            label = ComgateLimits.toLabel(request.label, request.orderNumber),
            refId = request.orderNumber,
            method = ComgateMappings.toComgateMethod(request.method),
            email = request.customerEmail,
            fullName = request.customerFullName,
            name = request.productCode.take(PRODUCT_CODE_MAX_LENGTH),
            lang = request.language,
            category = ComgateCreatePaymentRequest.CATEGORY_OTHER,
            delivery = ComgateCreatePaymentRequest.DELIVERY_ELECTRONIC,
            expirationTime = config.expirationTime(),
            urlPaid = request.returnUrls.paid,
            urlCancelled = request.returnUrls.cancelled,
            urlPending = request.returnUrls.pending
        )
        val response = apiClient.createPayment(comgateRequest)
        return CreatedPayment(
            providerReference = requireNotNull(response.transId),
            redirectUrl = requireNotNull(response.redirect),
            test = test
        )
    }

    /**
     * Gets the verified payment state by Comgate "status" method.
     * Docs: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-status, states: https://apidoc.comgate.cz/en/stavy-plateb
     */
    override fun getPaymentStatus(providerReference: String): ProviderPaymentState {
        val response = apiClient.getStatus(providerReference)
        if (response.transId != providerReference) {
            throw PaymentGatewayException(provider, null, "Comgate status returned a different transId", retryable = false)
        }
        val price = response.price?.toLongOrNull()
            ?: throw PaymentGatewayException(provider, null, "Comgate status has invalid price", retryable = false)
        val currency = response.curr
            ?: throw PaymentGatewayException(provider, null, "Comgate status has no currency", retryable = false)
        val amount = try {
            MinorUnitAmount(price, currency)
        } catch (e: IllegalArgumentException) {
            throw PaymentGatewayException(provider, null, "Comgate status has unsupported amount: ${e.message}", retryable = false)
        }
        return ProviderPaymentState(
            providerReference = providerReference,
            status = ComgateMappings.toPaymentStatus(response.status),
            rawStatus = requireNotNull(response.status),
            amount = amount,
            orderNumber = response.refId.orEmpty(),
            test = parseBoolean(response.test),
            usedMethod = ComgateMappings.toUsedMethod(response.method),
            errorReason = response.paymentErrorReason
        )
    }

    /**
     * Parses and authenticates a push notification (JSON for REST v2.0, form data for HTTP POST v1.0).
     * The status in the notification is ignored; the caller must verify it by [getPaymentStatus].
     * Docs: https://apidoc.comgate.cz/en/push-notifikace
     */
    override fun parseNotification(notification: IncomingNotification): NotificationReference {
        val credentials = config.credentials
            ?: throw PaymentGatewayException(provider, null, "Comgate credentials are not configured", retryable = true)
        val push = parsePush(notification)
        // Reason: constant-time comparison, and both values are always compared, to leak no timing information.
        val merchantOk = constantTimeEquals(push.merchant, credentials.merchantId)
        val secretOk = constantTimeEquals(push.secret, credentials.secret)
        if (!(merchantOk and secretOk)) {
            throw PaymentGatewayAuthenticationException(provider, "Comgate notification has invalid merchant or secret")
        }
        val transId = push.transId
        if (transId.isNullOrBlank() || !ComgateApiClient.isValidTransId(transId)) {
            throw PaymentNotificationFormatException(provider, "Comgate notification has no valid transId")
        }
        logger.info("Comgate notification received: transId=$transId, refId=${push.refId}, claimedStatus=${push.status}")
        return NotificationReference(transId)
    }

    /**
     * Full or partial refund by Comgate "refund" method; test payments are refunded by a test refund.
     * Docs: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-refund
     */
    override fun refund(request: RefundPaymentRequest) {
        if (request.amount.value <= 0 || request.amount.value > Int.MAX_VALUE) {
            throw PaymentGatewayException(provider, null, "Refund amount ${request.amount} is invalid", retryable = false)
        }
        apiClient.refund(
            ComgateRefundRequest(
                transId = request.providerReference,
                amount = request.amount.value.toInt(),
                test = request.test,
                refId = request.orderNumber
            )
        )
    }

    /**
     * Cancels a PENDING payment by Comgate "cancel" method.
     * Docs: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-cancel
     */
    override fun cancelPayment(providerReference: String) {
        apiClient.cancel(providerReference)
    }

    private fun parsePush(notification: IncomingNotification): ComgatePushNotification {
        val body = String(notification.body, Charsets.UTF_8)
        return try {
            if (notification.contentType?.lowercase()?.startsWith(FORM_CONTENT_TYPE) == true) {
                ComgatePushNotification.fromFormParameters(parseForm(body))
            } else {
                objectMapper.readValue(body, ComgatePushNotification::class.java)
            }
        } catch (e: Exception) {
            // Reason: never include the body in the error, it contains the secret.
            throw PaymentNotificationFormatException(provider, "Comgate notification cannot be parsed")
        }
    }

    private fun parseForm(body: String): Map<String, String> = body
        .split('&')
        .filter { it.isNotEmpty() }
        .associate { pair ->
            val parts = pair.split('=', limit = 2)
            val key = URLDecoder.decode(parts[0], Charsets.UTF_8)
            val value = if (parts.size > 1) URLDecoder.decode(parts[1], Charsets.UTF_8) else ""
            key to value
        }

    private fun parseBoolean(value: String?): Boolean = when (value?.trim()?.lowercase()) {
        "true" -> true
        "false" -> false
        else -> throw PaymentGatewayException(provider, null, "Comgate status has invalid test flag", retryable = false)
    }

    companion object {
        private const val FORM_CONTENT_TYPE = "application/x-www-form-urlencoded"
        private const val PRODUCT_CODE_MAX_LENGTH = 64

        /** Constant-time comparison of a received value with the expected secret value. */
        fun constantTimeEquals(received: String?, expected: String): Boolean =
            MessageDigest.isEqual(
                (received ?: "").toByteArray(Charsets.UTF_8),
                expected.toByteArray(Charsets.UTF_8)
            )
    }
}
