package org.xbery.artbeams.orders.domain

import org.slf4j.LoggerFactory

/**
 * Way an order is (or will be) paid. Stored in `orders.payment_method`.
 *
 * New payment methods add their own value here and confirm payments
 * through [org.xbery.artbeams.orders.service.OrderService.confirmPayment].
 *
 * @author Radek Beran
 */
enum class PaymentMethod(
    /** Human readable label shown to customers and administrators. */
    val label: String
) {
    /** Order is paid through SimpleShop.cz checkout (payment confirmed by SimpleShop callback). */
    SIMPLESHOP("SimpleShop"),

    /** Order is paid by bank transfer (QR payment), confirmed by the bank account pairing of the invoicing system. */
    BANK_TRANSFER("Bankovní převod"),

    /**
     * Order is paid online through a payment gateway connected in SimpleShop (e.g. Comgate: card, Apple Pay,
     * Google Pay, quick bank transfer buttons). Payment is confirmed by the gateway to SimpleShop, then by SimpleShop callback.
     */
    PAYMENT_GATEWAY("Online platba (platební brána)"),

    /** Order was created or its payment was confirmed manually by an administrator. */
    ADMIN_MANUAL("Ručně administrátorem"),

    /** Free product, no payment is required. */
    FREE("Zdarma");

    companion object {
        private val logger = LoggerFactory.getLogger(PaymentMethod::class.java)

        /**
         * Parses stored value of payment method. Unknown values are logged and returned as null
         * (payment method is then shown as unknown, never replaced by a guessed value).
         */
        fun fromStoredValue(value: String?): PaymentMethod? {
            if (value.isNullOrBlank()) return null
            return entries.find { it.name == value } ?: run {
                logger.error("Unknown stored payment method '$value'")
                null
            }
        }
    }
}
