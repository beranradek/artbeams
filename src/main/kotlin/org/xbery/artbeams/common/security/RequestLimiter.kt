package org.xbery.artbeams.common.security

import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.Ticker
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

/**
 * Limits the number of requests with the same key, for example an IP address, in a period that starts with the first request.
 * Counts are only in the memory of this instance of the application.
 * @author Radek Beran
 */
class RequestLimiter(
    private val maxRequests: Int,
    period: Duration,
    ticker: Ticker = Ticker.systemTicker()
) {
    private val counts = Caffeine
        .newBuilder()
        .expireAfterWrite(period)
        // Reason: many different addresses must not fill the memory.
        .maximumSize(MAX_KEYS)
        .ticker(ticker)
        .build<String, AtomicInteger>()

    /** Counts the request. Returns false when it is over the limit. */
    fun tryAcquire(key: String): Boolean = counts.get(key) { AtomicInteger() }.incrementAndGet() <= maxRequests

    private companion object {
        const val MAX_KEYS = 10_000L
    }
}
