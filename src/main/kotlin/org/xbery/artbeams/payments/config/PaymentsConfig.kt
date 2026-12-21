package org.xbery.artbeams.payments.config

import org.springframework.stereotype.Component
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.payments.domain.PaymentProvider

/**
 * Provider independent payment settings (application config table).
 *
 * @author Radek Beran
 */
@Component
class PaymentsConfig(
    private val appConfig: AppConfig
) {
    /** True if the SimpleShop checkout (bank transfer with invoice) is offered at checkout. */
    fun isSimpleShopEnabled(): Boolean = appConfig.findConfigOrDefault(Boolean::class, SIMPLESHOP_ENABLED_KEY, true)

    /** Provider priority when more gateways offer the same payment method. */
    fun providerPriority(): List<PaymentProvider> = appConfig
        .findConfigOrDefault(String::class, METHOD_PROVIDERS_KEY, PaymentProvider.COMGATE.name)
        .split(',')
        .mapNotNull { name -> PaymentProvider.entries.find { it.name == name.trim() } }

    companion object {
        const val SIMPLESHOP_ENABLED_KEY = "payments.simpleshop.enabled"
        const val METHOD_PROVIDERS_KEY = "payments.methodProviders"
    }
}
