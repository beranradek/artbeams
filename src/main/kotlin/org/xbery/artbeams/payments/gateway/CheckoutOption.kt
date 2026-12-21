package org.xbery.artbeams.payments.gateway

import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.payments.domain.PaymentProvider

/**
 * Payment option offered to the customer at checkout.
 * @param provider gateway processing the payment, or null for methods outside payment gateways (SimpleShop)
 *
 * @author Radek Beran
 */
data class CheckoutOption(
    val method: PaymentMethod,
    val provider: PaymentProvider?
) {
    /** Value of the radio button at checkout. */
    val code: String get() = method.name

    val label: String get() = method.label
}
