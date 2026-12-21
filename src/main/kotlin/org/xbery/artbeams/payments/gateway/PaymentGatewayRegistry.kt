package org.xbery.artbeams.payments.gateway

import org.springframework.stereotype.Component
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.payments.config.PaymentsConfig
import org.xbery.artbeams.payments.domain.PaymentProvider

/**
 * Registry of all payment gateway implementations (Spring beans).
 *
 * @author Radek Beran
 */
@Component
class PaymentGatewayRegistry(
    gateways: List<PaymentGateway>,
    private val paymentsConfig: PaymentsConfig
) {
    private val gatewaysByProvider: Map<PaymentProvider, PaymentGateway> = gateways.associateBy { it.provider }

    init {
        require(gatewaysByProvider.size == gateways.size) { "More payment gateways for one provider are registered" }
    }

    fun enabledGateways(): List<PaymentGateway> = gatewaysByProvider.values.filter { it.isEnabled() }

    /** True if at least one payment gateway is enabled. */
    fun anyGatewayEnabled(): Boolean = gatewaysByProvider.values.any { it.isEnabled() }

    /**
     * Returns gateway of the provider even when it is disabled for new checkouts.
     * Reason: notifications and status checks of existing payments must be processed after a gateway is disabled.
     * @throws PaymentGatewayException if no gateway is registered for the provider
     */
    fun requireRegistered(provider: PaymentProvider): PaymentGateway = gatewaysByProvider[provider]
        ?: throw PaymentGatewayException(provider, null, "Payment gateway $provider is not registered", retryable = false)

    /**
     * Returns enabled gateway of the provider.
     * @throws PaymentGatewayException if the provider has no gateway or the gateway is disabled
     */
    fun require(provider: PaymentProvider): PaymentGateway {
        val gateway = gatewaysByProvider[provider]
        if (gateway == null || !gateway.isEnabled()) {
            throw PaymentGatewayException(provider, null, "Payment gateway $provider is not enabled", retryable = false)
        }
        return gateway
    }

    /**
     * Options offered at checkout: online methods of enabled gateways (gateway order by provider priority, methods in the
     * order configured for the gateway), then SimpleShop when enabled. When two gateways offer the same method,
     * the provider with higher priority wins.
     */
    fun checkoutOptions(): List<CheckoutOption> {
        val priority = paymentsConfig.providerPriority()
        val orderedGateways = enabledGateways().sortedBy { gateway ->
            priority.indexOf(gateway.provider).let { if (it < 0) Int.MAX_VALUE else it }
        }
        val options = LinkedHashMap<PaymentMethod, CheckoutOption>()
        orderedGateways.forEach { gateway ->
            gateway.supportedMethods().forEach { method ->
                options.putIfAbsent(method, CheckoutOption(method, gateway.provider))
            }
        }
        if (paymentsConfig.isSimpleShopEnabled()) {
            options.putIfAbsent(PaymentMethod.SIMPLESHOP, CheckoutOption(PaymentMethod.SIMPLESHOP, null))
        }
        return options.values.toList()
    }

    /** Finds the checkout option of an online gateway method, or null if the method is not offered now. */
    fun findOnlineOption(method: PaymentMethod): CheckoutOption? =
        checkoutOptions().find { it.method == method && it.provider != null }
}
