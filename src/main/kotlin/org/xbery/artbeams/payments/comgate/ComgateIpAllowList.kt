package org.xbery.artbeams.payments.comgate

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.xbery.artbeams.payments.comgate.config.ComgateConfig
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * Allow-list of source IP addresses of Comgate push notifications. The list is loaded from Comgate
 * (once per 24 hours is enough according to the docs); the last loaded list is kept when a refresh fails.
 *
 * Docs: https://apidoc.comgate.cz/en/zabezpeceni ("Comgate IP ranges"): the range is only used for
 * transferring the payment result in the background (push notifications).
 *
 * @author Radek Beran
 */
@Component
class ComgateIpAllowList(
    private val config: ComgateConfig,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    private val httpClient: HttpClient by lazy {
        HttpClient
            .newBuilder()
            .connectTimeout(config.connectTimeout())
            .followRedirects(HttpClient.Redirect.NEVER)
            .build()
    }

    @Volatile
    private var ranges: List<Ipv4Range>? = null

    @Volatile
    private var loadedAt: Instant? = null

    @Volatile
    private var lastAttemptAt: Instant? = null

    enum class Decision { ALLOWED, DENIED, LIST_UNAVAILABLE }

    /** Decides whether a notification from the address can be processed. */
    fun check(remoteAddress: String?): Decision {
        if (!config.isNotificationIpCheckEnabled()) return Decision.ALLOWED
        val address = remoteAddress?.let { Ipv4Range.parseAddress(it) } ?: return Decision.DENIED
        if (extraRanges().any { it.contains(address) }) return Decision.ALLOWED
        val current = currentRanges() ?: return Decision.LIST_UNAVAILABLE
        return if (current.any { it.contains(address) }) Decision.ALLOWED else Decision.DENIED
    }

    private fun extraRanges(): List<Ipv4Range> = config.extraNotificationIpRanges().mapNotNull { value ->
        Ipv4Range.parse(value) ?: run {
            logger.error("Invalid IP range '$value' in ${ComgateConfig.NOTIFICATION_IP_RANGES_KEY}")
            null
        }
    }

    private fun currentRanges(): List<Ipv4Range>? {
        val now = Instant.now(clock)
        val loaded = loadedAt
        if (ranges == null || loaded == null || loaded.plus(REFRESH_INTERVAL).isBefore(now)) {
            refreshIfAllowed(now)
        }
        return ranges
    }

    @Synchronized
    private fun refreshIfAllowed(now: Instant) {
        val lastAttempt = lastAttemptAt
        // Reason: limits calls to Comgate when the list cannot be loaded (notifications are repeated often).
        if (lastAttempt != null && lastAttempt.plus(RETRY_INTERVAL).isAfter(now)) return
        lastAttemptAt = now
        try {
            val loaded = load()
            if (loaded.isEmpty()) {
                logger.error("Comgate IP list from ${config.ipListUrl()} is empty, keeping the previous list")
                return
            }
            ranges = loaded
            loadedAt = now
            logger.info("Comgate notification IP list loaded: ${loaded.size} ranges")
        } catch (e: Exception) {
            logger.error("Comgate IP list cannot be loaded from ${config.ipListUrl()}: ${e.javaClass.simpleName} ${e.message}")
        }
    }

    private fun load(): List<Ipv4Range> {
        val request = HttpRequest
            .newBuilder()
            .uri(URI.create(config.ipListUrl()))
            .timeout(config.requestTimeout())
            .GET()
            .build()
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
        check(response.statusCode() == 200) { "HTTP ${response.statusCode()}" }
        return response.body().lines().map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { line ->
            Ipv4Range.parse(line) ?: run {
                logger.warn("Ignoring invalid line in Comgate IP list")
                null
            }
        }
    }

    companion object {
        val REFRESH_INTERVAL: Duration = Duration.ofHours(24)
        val RETRY_INTERVAL: Duration = Duration.ofMinutes(1)
    }
}
