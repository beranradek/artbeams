package org.xbery.artbeams.emailworkflows.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.xbery.artbeams.common.tasks.service.BackgroundTaskService
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesTasks
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowRunInfo
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowDeliveryRepository
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowRunRepository
import java.time.Clock

/** Stops started workflow runs: unsubscribe by the recipient and refund of the product. */
@Service
class EmailWorkflowRunService(
    private val runs: EmailWorkflowRunRepository,
    private val deliveries: EmailWorkflowDeliveryRepository,
    private val taskService: BackgroundTaskService,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    fun findByUnsubscribeToken(token: String): EmailWorkflowRunInfo? =
        if (isWellFormedToken(token)) runs.findByUnsubscribeToken(token) else null

    /**
     * Stops all remaining e-mails of the run identified by the token.
     * Returns the run or null for an unknown token. Repeated unsubscribe changes nothing.
     */
    @Transactional
    fun unsubscribe(token: String): EmailWorkflowRunInfo? {
        val run = findByUnsubscribeToken(token) ?: return null
        if (!run.cancelled) {
            cancelRun(run.id, REASON_UNSUBSCRIBED)
            logger.info("E-mail workflow run {} was unsubscribed by the recipient", run.id)
        }
        return run.copy(cancelled = true)
    }

    /** Stops all active runs of the user and product, e.g. after a refund. Returns the number of stopped runs. */
    @Transactional
    fun cancelForUserAndProduct(userId: String, productId: String, reason: String): Int {
        val runIds = runs.findActiveRunIds(userId, productId)
        runIds.forEach { cancelRun(it, reason) }
        return runIds.size
    }

    private fun cancelRun(runId: String, reason: String) {
        val now = clock.instant()
        if (runs.cancel(runId, now, reason)) {
            // Reason: tasks first, as when an administrator cancels one task. Another order could end in a deadlock.
            taskService.cancelByOwner(EmailSeriesTasks.ownerOfRun(runId), reason)
            deliveries.cancelPendingOfRun(runId, now, reason)
        }
    }

    companion object {
        const val REASON_UNSUBSCRIBED = "Unsubscribed by recipient"
        const val REASON_REFUNDED = "Order refunded"
        private val TOKEN_REGEX = Regex("^[A-Za-z0-9]{20,64}$")

        fun isWellFormedToken(token: String): Boolean = TOKEN_REGEX.matches(token)
    }
}
