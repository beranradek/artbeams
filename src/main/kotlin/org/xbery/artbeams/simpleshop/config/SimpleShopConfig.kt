package org.xbery.artbeams.simpleshop.config

import org.springframework.stereotype.Component
import org.xbery.artbeams.config.repository.AppConfig

/**
 * Configuration for SimpleShop.cz API integration.
 * @author Radek Beran
 */
@Component
class SimpleShopConfig(
    private val appConfig: AppConfig
) {
    /**
     * SimpleShop API base URL (e.g., https://api.simpleshop.cz/v2)
     */
    fun getApiBaseUrl(): String = appConfig.findConfig("simpleshop.api.baseUrl")
        ?: "https://api.simpleshop.cz/v2"

    /**
     * SimpleShop user email for authentication
     */
    fun getEmail(): String? = appConfig.findConfig("simpleshop.api.email")

    /**
     * SimpleShop API key for authentication
     */
    fun getApiKey(): String? = appConfig.findConfig("simpleshop.api.key")

    /**
     * Check if SimpleShop integration is configured
     */
    fun isConfigured(): Boolean = !getEmail().isNullOrBlank() && !getApiKey().isNullOrBlank()

    /**
     * Secret for server-to-server SimpleShop webhooks (/ordered, /paid). Null if not configured.
     */
    fun getWebhookSecret(): String? = findSecret(WEBHOOK_SECRET_KEY)

    /**
     * Secret for the delivery page (/doruceni) that customers' browsers are redirected to.
     * Historically also used for the webhooks. Null if not configured.
     */
    fun getDeliveryPageSecret(): String? = findSecret(DELIVERY_PAGE_SECRET_KEY)

    /**
     * True if every payment callback must be verified against SimpleShop API (the document must be paid there).
     * Disabled unless explicitly enabled, to keep existing SimpleShop webhook URLs working.
     */
    fun isPaymentVerificationViaApiEnabled(): Boolean =
        appConfig.findConfigOrDefault(Boolean::class, VERIFY_PAYMENT_VIA_API_KEY, false)

    /**
     * IDs of SimpleShop payment methods (SimpleShop variable {id_payment_method}) that represent a bank transfer.
     */
    fun getBankTransferPaymentMethodIds(): Set<String> = findIdSet(BANK_TRANSFER_PAYMENT_METHOD_IDS_KEY)

    /**
     * IDs of SimpleShop payment methods (SimpleShop variable {id_payment_method}) that represent an online payment
     * through a payment gateway connected in SimpleShop (e.g. Comgate card payment).
     */
    fun getGatewayPaymentMethodIds(): Set<String> = findIdSet(GATEWAY_PAYMENT_METHOD_IDS_KEY)

    private fun findIdSet(key: String): Set<String> = appConfig
        .findConfig(key)
        ?.split(',')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.toSet()
        ?: emptySet()

    private fun findSecret(key: String): String? = appConfig.findConfig(key)?.trim()?.takeIf { isRealSecret(it) }

    companion object {
        const val WEBHOOK_SECRET_KEY = "invoicingSystem.webhookSecret"
        const val DELIVERY_PAGE_SECRET_KEY = "invoicingSystem.secret"
        const val VERIFY_PAYMENT_VIA_API_KEY = "simpleshop.callback.verifyPaymentViaApi"
        const val BANK_TRANSFER_PAYMENT_METHOD_IDS_KEY = "simpleshop.bankTransferPaymentMethodIds"
        const val GATEWAY_PAYMENT_METHOD_IDS_KEY = "simpleshop.gatewayPaymentMethodIds"

        /** Recommended minimal length of a secret; shorter secrets are accepted (compatibility), but logged as weak. */
        const val RECOMMENDED_MIN_SECRET_LENGTH = 32

        // Reason: insert_config.sql template contains placeholder "???" that must never be accepted as a secret.
        private fun isRealSecret(value: String): Boolean = value.isNotEmpty() && !value.contains("???")
    }
}
