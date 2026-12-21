package org.xbery.artbeams.payments.comgate

import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.payments.domain.PaymentProvider
import org.xbery.artbeams.payments.domain.PaymentStatus
import org.xbery.artbeams.payments.gateway.PaymentGatewayException

/**
 * Explicit mapping between Comgate values and our domain values.
 *
 * @author Radek Beran
 */
object ComgateMappings {
    /**
     * Our payment methods to Comgate "method" values (method groups and Apple Pay / Google Pay redirect methods).
     * Docs: https://apidoc.comgate.cz/en/metody-platebni-brany ("Groups of methods"),
     * https://apidoc.comgate.cz/en/applepay-a-googlepay
     */
    private val METHODS: Map<PaymentMethod, String> = linkedMapOf(
        PaymentMethod.ONLINE_CARD to "CARD_ALL",
        PaymentMethod.ONLINE_BANK to "BANK_ONLY",
        PaymentMethod.APPLE_PAY to "APPLEPAY_REDIRECT",
        PaymentMethod.GOOGLE_PAY to "GOOGLEPAY_REDIRECT"
    )

    /** Payment methods which Comgate can process. */
    val SUPPORTED_METHODS: Set<PaymentMethod> = METHODS.keys

    /**
     * Returns Comgate "method" value for create payment.
     * Docs: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-create (field method).
     */
    fun toComgateMethod(method: PaymentMethod): String = METHODS[method]
        ?: throw PaymentGatewayException(PaymentProvider.COMGATE, null, "Payment method $method is not supported by Comgate", false)

    /**
     * Maps Comgate payment status ("status" of status method / push notification) to [PaymentStatus].
     * Comgate has no refund status; REFUNDED is set only by our refund call.
     * Docs: https://apidoc.comgate.cz/en/stavy-plateb, https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-status
     * @throws PaymentGatewayException for a missing or undocumented status
     */
    fun toPaymentStatus(comgateStatus: String?): PaymentStatus = when (comgateStatus) {
        "PENDING" -> PaymentStatus.PENDING

        "AUTHORIZED" -> PaymentStatus.AUTHORIZED

        "PAID" -> PaymentStatus.PAID

        "CANCELLED" -> PaymentStatus.CANCELLED

        else -> throw PaymentGatewayException(
            PaymentProvider.COMGATE,
            null,
            "Unknown Comgate payment status '$comgateStatus'",
            retryable = false
        )
    }

    /**
     * Maps the method used by the payer ("method" of status method, e.g. CARD_CZ_CSOB_2, BANK_CZ_KB_PSD2) to our method.
     * @return null if the method is missing or not recognized (the selected method is kept then)
     */
    fun toUsedMethod(comgateMethod: String?): PaymentMethod? {
        val method = comgateMethod?.trim()?.uppercase() ?: return null
        return when {
            method.startsWith("APPLEPAY") -> PaymentMethod.APPLE_PAY
            method.startsWith("GOOGLEPAY") -> PaymentMethod.GOOGLE_PAY
            method.startsWith("CARD_") -> PaymentMethod.ONLINE_CARD
            method.startsWith("BANK_") -> PaymentMethod.ONLINE_BANK
            else -> null
        }
    }
}
