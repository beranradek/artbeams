package org.xbery.artbeams.mcp.server

import org.springframework.stereotype.Component
import org.xbery.artbeams.common.security.RequestLimiter
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.config.McpProperties
import java.time.Duration

/** The user reached a limit. The message is sent to the agent. */
class RateLimitException(
    message: String
) : RuntimeException(message)

/**
 * Limits of agents for one user, common for all agents of the user. Counts are in memory, so a restart of the application starts
 * them from zero.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class McpRateLimiter(
    properties: McpProperties
) {
    private val limits = properties.limits
    private val calls = RequestLimiter(limits.callsPerMinute, MINUTE)
    private val changes = listOf(
        Limit(RequestLimiter(limits.changesPerMinute, MINUTE), "${limits.changesPerMinute} changes in a minute"),
        Limit(RequestLimiter(limits.changesPerHour, HOUR), "${limits.changesPerHour} changes in an hour")
    )
    private val uploads = listOf(
        Limit(RequestLimiter(limits.uploadsPerHour, HOUR), "${limits.uploadsPerHour} uploads in an hour"),
        Limit(RequestLimiter(limits.uploadsPerDay, DAY), "${limits.uploadsPerDay} uploads in a day")
    )
    private val uploadedKilobytes = listOf(
        Limit(RequestLimiter(limits.uploadMegabytesPerHour * KILO, HOUR), "${limits.uploadMegabytesPerHour} MB of uploads in an hour"),
        Limit(RequestLimiter(limits.uploadMegabytesPerDay * KILO, DAY), "${limits.uploadMegabytesPerDay} MB of uploads in a day")
    )

    fun countCall(userId: String) = count(listOf(Limit(calls, "${limits.callsPerMinute} calls in a minute")), userId)

    fun countChange(userId: String) = count(changes, userId)

    fun countUpload(userId: String, bytes: Int) {
        count(uploads, userId)
        count(uploadedKilobytes, userId, bytes / KILO + 1)
    }

    private fun count(limits: List<Limit>, userId: String, amount: Int = 1) {
        limits.forEach { limit ->
            if (!limit.limiter.tryAcquire(userId, amount)) {
                throw RateLimitException("The limit of ${limit.description} was reached. Wait, or do the rest in the administration.")
            }
        }
    }

    private class Limit(
        val limiter: RequestLimiter,
        val description: String
    )

    private companion object {
        val MINUTE: Duration = Duration.ofMinutes(1)
        val HOUR: Duration = Duration.ofHours(1)
        val DAY: Duration = Duration.ofDays(1)
        const val KILO = 1024
    }
}
