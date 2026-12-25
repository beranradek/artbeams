package org.xbery.artbeams.common.tasks.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import org.xbery.artbeams.common.tasks.domain.BackgroundTask
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskResult
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskStatus
import org.xbery.artbeams.common.tasks.domain.PermanentTaskFailureException
import org.xbery.artbeams.common.tasks.repository.BackgroundTaskRepository
import java.time.Clock
import java.time.Duration
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import jakarta.annotation.PreDestroy

/** Processes due background tasks one by one: attempt, retry with a growing delay, giving up. */
@Service
class BackgroundTaskProcessor(
    private val repository: BackgroundTaskRepository,
    handlers: List<BackgroundTaskHandler>,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    private val handlersByKind: Map<String, BackgroundTaskHandler> =
        handlers.flatMap { handler -> handler.kinds.map { it.name to handler } }.let { pairs ->
            require(pairs.distinctBy { it.first }.size == pairs.size) { "More handlers of the same kind of background tasks" }
            pairs.toMap()
        }

    /** Held while this application instance processes tasks. */
    private val processing = Semaphore(1)

    @Volatile
    private var stopping = false

    fun processDue() {
        // Reason: a run in progress takes also the tasks added in the meantime, the rest is done by the next scheduled run.
        if (!processing.tryAcquire()) return
        try {
            repeat(MAX_TASKS_PER_RUN) {
                if (stopping) return
                val now = clock.instant()
                // Reason: tasks are claimed one by one, so a slow external service cannot use up the leases of waiting tasks
                // and a new task with a higher priority waits for one task at most.
                val task = repository.claimNext(handlersByKind.keys, now, now.plus(LEASE_DURATION)) ?: return
                process(task, handlersByKind.getValue(task.kind))
            }
        } finally {
            processing.release()
        }
    }

    /** Lets an e-mail that is being sent finish before the database is closed; otherwise it would be sent again after the restart. */
    @PreDestroy
    fun stop() {
        stopping = true
        if (!processing.tryAcquire(SHUTDOWN_WAIT.toSeconds(), TimeUnit.SECONDS)) {
            logger.warn("Background task is still in progress during shutdown, it will be repeated")
        }
    }

    private fun process(task: BackgroundTask, handler: BackgroundTaskHandler) {
        val result = try {
            // Reason: only attempts that never ended (e.g. the application was killed each time) can get over the limit.
            if (task.attempts > handler.retryPolicy.maxAttempts) {
                throw PermanentTaskFailureException("The application stopped during the last attempt")
            }
            handler.execute(task)
        } catch (e: Exception) {
            handleFailure(task, handler, e)
            return
        }
        val now = clock.instant()
        val saved = when (result) {
            is BackgroundTaskResult.Done -> repository.finish(task, BackgroundTaskStatus.DONE, now)
            is BackgroundTaskResult.NotNow -> repository.postpone(task, result.nextAttemptAt)
            is BackgroundTaskResult.Cancelled -> repository.finish(task, BackgroundTaskStatus.CANCELLED, now, result.reason)
        }
        if (saved) {
            logger.info("Background task {} {}: {}", task.kind, task.key, result)
        } else {
            logClaimLost(task)
        }
    }

    private fun handleFailure(task: BackgroundTask, handler: BackgroundTaskHandler, error: Exception) {
        val permanent = error is PermanentTaskFailureException
        val reason = if (permanent) error.message.orEmpty() else BackgroundTaskErrors.describe(error)
        val now = clock.instant()
        val retryAt = if (permanent) null else handler.retryPolicy.nextAttemptAt(now, task.attempts)
        val saved = if (retryAt == null) {
            transactionTemplate.execute {
                repository.finish(task, BackgroundTaskStatus.FAILED, now, reason).also { finished ->
                    if (finished) {
                        handler.onGivenUp(
                            task.copy(
                                status = BackgroundTaskStatus.FAILED,
                                nextAttemptAt = null,
                                claimedUntil = null,
                                finishedAt = now,
                                lastError = reason
                            )
                        )
                    }
                }
            }
        } else {
            repository.retryAt(task, retryAt, reason)
        }
        if (!saved) {
            logClaimLost(task)
            return
        }
        if (retryAt == null) {
            logger.error("Background task {} {} was given up after attempt {}: {}", task.kind, task.key, task.attempts, reason)
        } else {
            logger.warn("Background task {} {} failed in attempt {}, next attempt at {}: {}", task.kind, task.key, task.attempts, retryAt, reason)
        }
        handler.onFailedAttempt(BackgroundTaskFailure(task, error, reason, retryAt))
    }

    private fun logClaimLost(task: BackgroundTask) {
        logger.warn("Result of background task {} {} was ignored, the task was deleted, cancelled or taken over", task.kind, task.key)
    }

    companion object {
        private const val MAX_TASKS_PER_RUN = 100

        /** Longer than the timeouts of the external services together. */
        val LEASE_DURATION: Duration = Duration.ofMinutes(10)

        /** Heroku kills the application 30 seconds after the request to stop. */
        private val SHUTDOWN_WAIT = Duration.ofSeconds(20)
    }
}
