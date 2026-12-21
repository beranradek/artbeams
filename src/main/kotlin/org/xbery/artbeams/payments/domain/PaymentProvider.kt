package org.xbery.artbeams.payments.domain

/**
 * Payment service provider (payment gateway operator).
 *
 * @author Radek Beran
 */
enum class PaymentProvider {
    /** Comgate payment gateway, https://apidoc.comgate.cz/ */
    COMGATE,

    /** Stripe (not implemented yet, reserved for a future gateway). */
    STRIPE
}
