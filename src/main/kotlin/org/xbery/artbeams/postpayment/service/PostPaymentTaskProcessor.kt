package org.xbery.artbeams.postpayment.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.repository.OrderRepository
import org.xbery.artbeams.postpayment.domain.PermanentTaskFailureException
import org.xbery.artbeams.postpayment.domain.PostPaymentTask
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskStatus
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskType
import org.xbery.artbeams.postpayment.repository.PostPaymentTaskRepository
import org.xbery.artbeams.systemevents.domain.SystemEventType
import org.xbery.artbeams.systemevents.service.SystemEventLogService
import java.time.Clock
import java.time.Duration
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import jakarta.annotation.PreDestroy

/** Processes due post-payment tasks: attempt, retry with a growing delay, giving up with an alert for the administrator. */
@Service
class PostPaymentTaskProcessor(
    private val taskRepository: PostPaymentTaskRepository,
    private val orderRepository: OrderRepository,
    private val executor: PostPaymentTaskExecutor,
    private val systemEventLogService: SystemEventLogService,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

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
                // Reason: tasks are claimed one by one, so a slow external service cannot use up the leases of waiting tasks.
                val task = taskRepository.claimNext(now, now.plus(LEASE_DURATION)) ?: return
                process(task)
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
            logger.warn("Post-payment task is still in progress during shutdown, it will be repeated")
        }
    }

    private fun process(task: PostPaymentTask) {
        // Reason: tasks are deleted together with the order.
        val order = orderRepository.findById(task.orderId) ?: return
        if (!order.state.isAfterPayment()) {
            taskRepository.finish(task, PostPaymentTaskStatus.CANCELLED, clock.instant(), "Order is in state ${order.state}")
            logger.info("Post-payment task {} of order {} was cancelled, order is in state {}", task.type, order.id, order.state)
            return
        }
        try {
            executor.execute(task, order)
        } catch (e: Exception) {
            handleFailure(task, order, e)
            return
        }
        if (!taskRepository.finish(task, PostPaymentTaskStatus.DONE, clock.instant())) {
            logger.warn("Post-payment task {} of order {} was done after its lease expired", task.type, order.id)
        }
    }

    private fun handleFailure(task: PostPaymentTask, order: Order, error: Exception) {
        val reason = if (error is PermanentTaskFailureException) error.message.orEmpty() else PostPaymentErrors.describe(error)
        val now = clock.instant()
        val retryAt = if (error is PermanentTaskFailureException) null else PostPaymentRetryPolicy.nextAttemptAt(now, task.attempts)
        val step = "${task.type.label} of paid order ${order.orderNumber} failed"
        if (retryAt == null) {
            logger.error("{}, giving up after attempt {}: {}", step, task.attempts, reason)
            transactionTemplate.executeWithoutResult {
                if (taskRepository.finish(task, PostPaymentTaskStatus.FAILED, now, reason) && task.type != PostPaymentTaskType.ADMIN_ALERT) {
                    taskRepository.restart(order.id, PostPaymentTaskType.ADMIN_ALERT, order.id, now, notDoneAfter = now)
                }
            }
            logSystemEvent(order, "$step, no more automatic attempts (attempts: ${task.attempts}). Solve it in the order detail.", error, reason)
        } else {
            logger.warn("{} in attempt {}, next attempt at {}: {}", step, task.attempts, retryAt, reason)
            taskRepository.retryAt(task, retryAt, reason)
            if (task.attempts == 1) {
                logSystemEvent(order, "$step, it will be repeated automatically", error, reason)
            }
        }
    }

    private fun logSystemEvent(order: Order, message: String, error: Exception, reason: String) {
        systemEventLogService.logError(
            ctx = null,
            eventType = SystemEventType.POST_PAYMENT_PROCESSING_FAILED,
            message = message,
            throwable = error,
            entityType = "ORDER",
            entityId = order.id,
            details = reason
        )
    }

    companion object {
        private const val MAX_TASKS_PER_RUN = 100

        /** Longer than the timeouts of the external services together. */
        val LEASE_DURATION: Duration = Duration.ofMinutes(10)

        /** Heroku kills the application 30 seconds after the request to stop. */
        private val SHUTDOWN_WAIT = Duration.ofSeconds(20)
    }
}
