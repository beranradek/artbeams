package org.xbery.artbeams.payments.gateway

import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.payments.domain.MinorUnitAmount
import org.xbery.artbeams.payments.domain.PaymentStatus

/**
 * URLs where the provider returns the payer's browser. These URLs are never trusted: the return page
 * always verifies the status with the provider server-side.
 */
data class ReturnUrls(
    val paid: String,
    val cancelled: String,
    val pending: String
)

/**
 * Request to create a payment on a hosted payment page of the provider.
 * @param orderNumber our order reference given to the provider
 * @param label short product description for the provider administration
 * @param productCode product identifier (slug) for provider statistics
 */
data class CreatePaymentRequest(
    val orderId: String,
    val orderNumber: String,
    val amount: MinorUnitAmount,
    val label: String,
    val productCode: String,
    val method: PaymentMethod,
    val customerEmail: String,
    val customerFullName: String,
    val returnUrls: ReturnUrls,
    val language: String = "cs",
    val country: String = "CZ"
)

/**
 * Payment created by the provider.
 * @param providerReference provider transaction id
 * @param redirectUrl hosted payment page; must be used without modification
 */
data class CreatedPayment(
    val providerReference: String,
    val redirectUrl: String,
    val test: Boolean
)

/**
 * State of a payment verified server-side with the provider (already mapped to our [PaymentStatus]).
 * @param rawStatus status value as reported by the provider
 * @param orderNumber our order reference as stored at the provider
 * @param usedMethod method really used by the payer, when the provider reports it
 * @param errorReason rejection reason of the last attempt, when reported
 */
data class ProviderPaymentState(
    val providerReference: String,
    val status: PaymentStatus,
    val rawStatus: String,
    val amount: MinorUnitAmount,
    val orderNumber: String,
    val test: Boolean,
    val usedMethod: PaymentMethod?,
    val errorReason: String?
)

/**
 * Raw notification received from the provider (webhook / push).
 */
class IncomingNotification(
    val contentType: String?,
    val body: ByteArray,
    val remoteAddress: String?
) {
    // Reason: the body can contain shared secrets, never print it.
    override fun toString(): String = "IncomingNotification(contentType=$contentType, bodyLength=${body.size}, remoteAddress=$remoteAddress)"
}

/**
 * Authenticated notification: only the reference of the payment to verify (never the final status).
 */
data class NotificationReference(
    val providerReference: String
)

/**
 * Request to refund a paid payment.
 * @param orderNumber reference of the refund for the provider administration
 */
data class RefundPaymentRequest(
    val providerReference: String,
    val amount: MinorUnitAmount,
    val orderNumber: String,
    val test: Boolean
)
