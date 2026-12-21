package org.xbery.artbeams.payments.comgate.config

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.xbery.artbeams.config.repository.AppConfig
import java.time.Duration

/**
 * Configuration of Comgate payment gateway.
 *
 * Non-secret settings are in the application config table ([AppConfig], editable in administration).
 * Credentials (merchant id, secret) come only from Spring properties bound to environment variables
 * `COMGATE_MERCHANT_ID` and `COMGATE_SECRET`, see docs/payments/COMGATE.md.
 *
 * @author Radek Beran
 */
@Component
class ComgateConfig(
    private val appConfig: AppConfig,
    @Value("\${artbeams.payments.comgate.merchant-id:}") merchantId: String,
    @Value("\${artbeams.payments.comgate.secret:}") secret: String
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    /** Credentials, or null if they are not configured. */
    val credentials: ComgateCredentials? =
        if (merchantId.isNotBlank() && secret.isNotBlank()) ComgateCredentials(merchantId.trim(), secret.trim()) else null

    /** True if Comgate is enabled in config AND credentials are available. */
    fun isEnabled(): Boolean {
        val enabledFlag = appConfig.findConfigOrDefault(Boolean::class, ENABLED_KEY, false)
        if (enabledFlag && credentials == null) {
            logger.error("Comgate is enabled by $ENABLED_KEY, but credentials are missing (COMGATE_MERCHANT_ID, COMGATE_SECRET)")
            return false
        }
        return enabledFlag
    }

    /**
     * True if payments are created in Comgate test mode (parameter "test" of create payment).
     * Defaults to true, so a missing setting never creates production payments.
     */
    fun isTest(): Boolean = appConfig.findConfigOrDefault(Boolean::class, TEST_KEY, true)

    /** Base URL of Comgate API without trailing slash. */
    fun apiBaseUrl(): String = appConfig.findConfigOrDefault(String::class, API_BASE_URL_KEY, DEFAULT_API_BASE_URL).trimEnd('/')

    /** Names of enabled payment methods (our PaymentMethod names), in display order. */
    fun methodNames(): List<String> = appConfig
        .findConfigOrDefault(String::class, METHODS_KEY, DEFAULT_METHODS)
        .split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    /**
     * Payment expiration ("expirationTime" of create payment), or null to use the setting of the Client Portal.
     * Invalid values are ignored with an error log.
     */
    fun expirationTime(): String? {
        val value = appConfig.findConfig(EXPIRATION_TIME_KEY)?.trim()
        if (value.isNullOrEmpty()) return null
        return if (isValidExpirationTime(value)) {
            value
        } else {
            logger.error("Invalid $EXPIRATION_TIME_KEY '$value', allowed is e.g. 30m, 10h, 2d within 30 minutes and 7 days")
            null
        }
    }

    /** True if push notifications are accepted only from Comgate IP ranges (default true). */
    fun isNotificationIpCheckEnabled(): Boolean = appConfig.findConfigOrDefault(Boolean::class, NOTIFICATION_IP_CHECK_KEY, true)

    /** Extra allowed source IP ranges of notifications (IPv4 or IPv4/MASK), e.g. for a local mock server. */
    fun extraNotificationIpRanges(): List<String> = appConfig
        .findConfigOrDefault(String::class, NOTIFICATION_IP_RANGES_KEY, "")
        .split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    /** URL of the list of Comgate IP ranges used for push notifications. */
    fun ipListUrl(): String = appConfig.findConfigOrDefault(String::class, IP_LIST_URL_KEY, DEFAULT_IP_LIST_URL)

    fun connectTimeout(): Duration = Duration.ofSeconds(appConfig.findConfigOrDefault(Long::class, CONNECT_TIMEOUT_KEY, 5L))

    fun requestTimeout(): Duration = Duration.ofSeconds(appConfig.findConfigOrDefault(Long::class, REQUEST_TIMEOUT_KEY, 15L))

    companion object {
        const val ENABLED_KEY = "payments.comgate.enabled"
        const val TEST_KEY = "payments.comgate.test"
        const val API_BASE_URL_KEY = "payments.comgate.apiBaseUrl"
        const val METHODS_KEY = "payments.comgate.methods"
        const val EXPIRATION_TIME_KEY = "payments.comgate.expirationTime"
        const val CONNECT_TIMEOUT_KEY = "payments.comgate.connectTimeoutSeconds"
        const val REQUEST_TIMEOUT_KEY = "payments.comgate.requestTimeoutSeconds"
        const val NOTIFICATION_IP_CHECK_KEY = "payments.comgate.notificationIpCheck"
        const val NOTIFICATION_IP_RANGES_KEY = "payments.comgate.notificationIpRanges"
        const val IP_LIST_URL_KEY = "payments.comgate.ipListUrl"

        const val DEFAULT_API_BASE_URL = "https://payments.comgate.cz"
        const val DEFAULT_METHODS = "ONLINE_CARD,ONLINE_BANK"

        /** Docs: https://apidoc.comgate.cz/en/zabezpeceni ("Comgate IP ranges"); HTTPS variant of the documented URL. */
        const val DEFAULT_IP_LIST_URL = "https://payments.comgate.cz/ips-v4"

        private val EXPIRATION_REGEX = Regex("^([1-9][0-9]*)([mhd])$")
        private val MIN_EXPIRATION: Duration = Duration.ofMinutes(30)
        private val MAX_EXPIRATION: Duration = Duration.ofDays(7)

        /**
         * Validates "expirationTime": an integer followed by m, h or d; units cannot be combined;
         * the length must be between 30 minutes and 7 days.
         * Docs: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-create (field expirationTime).
         */
        fun isValidExpirationTime(value: String): Boolean {
            val match = EXPIRATION_REGEX.matchEntire(value) ?: return false
            // Reason: limit the number before conversion to avoid overflow of Duration for huge values.
            val amount = match.groupValues[1].toLongOrNull()?.takeIf { it <= MAX_EXPIRATION.toMinutes() } ?: return false
            val duration = when (match.groupValues[2]) {
                "m" -> Duration.ofMinutes(amount)
                "h" -> Duration.ofHours(amount)
                else -> Duration.ofDays(amount)
            }
            return duration >= MIN_EXPIRATION && duration <= MAX_EXPIRATION
        }
    }
}
