package org.xbery.artbeams.payments.domain

import org.xbery.artbeams.orders.domain.PaymentMethod

/**
 * Spring application event published once, when a verified gateway payment confirmed an order
 * (order changed to PAID). Extension point for future invoicing of gateway payments: add an event listener.
 *
 * @author Radek Beran
 */
data class GatewayPaymentConfirmedEvent(
    val orderId: String,
    val orderNumber: String,
    val paymentId: String,
    val provider: PaymentProvider,
    val providerReference: String,
    val method: PaymentMethod,
    val amount: MinorUnitAmount,
    val test: Boolean
)
