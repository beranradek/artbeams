package org.xbery.artbeams.payments.gateway

import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.payments.domain.PaymentProvider

/**
 * Provider-neutral payment gateway with a hosted payment page (no card data on our server).
 * Implementations: Comgate (now), Stripe (later). All methods throw [PaymentGatewayException] on errors.
 *
 * @author Radek Beran
 */
interface PaymentGateway {
    val provider: PaymentProvider

    /** True if the gateway is enabled in configuration and has credentials. */
    fun isEnabled(): Boolean

    /** Payment methods offered at checkout, in display order. */
    fun supportedMethods(): List<PaymentMethod>

    /** Creates a payment and returns the hosted payment page URL. */
    fun createPayment(request: CreatePaymentRequest): CreatedPayment

    /** Gets the current state of the payment from the provider (server-side verification). */
    fun getPaymentStatus(providerReference: String): ProviderPaymentState

    /**
     * Parses and authenticates a notification from the provider.
     * @return reference of the payment whose state must be verified by [getPaymentStatus]
     * @throws PaymentGatewayAuthenticationException if the notification is not authentic
     */
    fun parseNotification(notification: IncomingNotification): NotificationReference

    /** Refunds the given amount of a paid payment. Success = the provider accepted the refund. */
    fun refund(request: RefundPaymentRequest)

    /** Cancels a payment that is not paid yet. */
    fun cancelPayment(providerReference: String)
}
