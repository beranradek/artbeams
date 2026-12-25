package org.xbery.artbeams.common.tasks.domain

import java.time.Duration
import java.time.Instant

/** Delays between the attempts of a task. The task is given up when they are used up. */
data class RetryPolicy(
    val delays: List<Duration>
) {
    val maxAttempts: Int = delays.size + 1

    /** Time of the next attempt after the given number of failed attempts, or null when the limit is reached. */
    fun nextAttemptAt(now: Instant, failedAttempts: Int): Instant? = delays.getOrNull(failedAttempts - 1)?.let { now.plus(it) }

    companion object {
        /** Growing delays: 10 attempts in about 24 hours. */
        val ONE_DAY = RetryPolicy(listOf(1L, 5, 15, 30, 60, 120, 240, 360, 600).map(Duration::ofMinutes))

        /** As [ONE_DAY], then once a day for 30 days. For messages that must survive a long outage of the mail service. */
        val ONE_MONTH = RetryPolicy(ONE_DAY.delays + List(30) { Duration.ofDays(1) })
    }
}
