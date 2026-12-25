package org.xbery.artbeams.common.health.service

import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.xbery.artbeams.common.health.repository.HealthRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import jakarta.annotation.PreDestroy

/**
 * Checks that the application can use its database.
 *
 * Reason: The endpoint is public. At most one check runs at a time and its result is reused for a few seconds, so many requests
 * cannot take all connections. The own thread limits the waiting time, a connection pool without a database waits 30 seconds.
 * @author Radek Beran
 */
@Service
class HealthService(
    private val healthRepository: HealthRepository,
    private val clock: Clock
) {
    private val logger: Logger = LoggerFactory.getLogger(this::class.java)
    private val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "health-check").apply { isDaemon = true } }
    private var lastCheck: Check? = null

    fun isHealthy(): Boolean = try {
        currentCheck().get(MAX_WAIT.toMillis(), TimeUnit.MILLISECONDS)
        true
    } catch (e: ExecutionException) {
        logger.error("Health check failed: ${e.cause?.message}")
        false
    } catch (e: TimeoutException) {
        logger.error("Health check failed: database did not answer in ${MAX_WAIT.toSeconds()} s")
        false
    }

    @Synchronized
    private fun currentCheck(): Future<*> {
        val now = clock.instant()
        lastCheck?.let { if (!it.result.isDone || now < it.started + RESULT_VALIDITY) return it.result }
        return executor.submit { healthRepository.pingDatabase() }.also { lastCheck = Check(now, it) }
    }

    @PreDestroy
    fun shutdown() {
        executor.shutdownNow()
    }

    private class Check(
        val started: Instant,
        val result: Future<*>
    )

    companion object {
        private val RESULT_VALIDITY = Duration.ofSeconds(5)
        private val MAX_WAIT = Duration.ofSeconds(3)
    }
}
