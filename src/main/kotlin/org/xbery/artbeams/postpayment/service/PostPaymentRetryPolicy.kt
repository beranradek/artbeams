package org.xbery.artbeams.postpayment.service

import java.time.Duration
import java.time.Instant

/** Growing delays between attempts of a post-payment task: 10 attempts in about 24 hours. */
object PostPaymentRetryPolicy {
    private val DELAYS = listOf(1L, 5, 15, 30, 60, 120, 240, 360, 600).map(Duration::ofMinutes)

    val MAX_ATTEMPTS = DELAYS.size + 1

    /** Time of the next attempt after the given number of failed attempts, or null when the limit is reached. */
    fun nextAttemptAt(now: Instant, failedAttempts: Int): Instant? = DELAYS.getOrNull(failedAttempts - 1)?.let { now.plus(it) }
}
