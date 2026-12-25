package org.xbery.artbeams.common.tasks.service

import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.overview.ResultPage
import org.xbery.artbeams.common.security.PersonalDataMasker
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskLink
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskOverview
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskOverviewItem
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskStatus
import org.xbery.artbeams.common.tasks.repository.BackgroundTaskRepository
import java.time.Clock

/** Overview of all background tasks for administrators, with restart and cancellation of single tasks. */
@Service
class BackgroundTaskAdminService(
    private val repository: BackgroundTaskRepository,
    handlers: List<BackgroundTaskHandler>,
    private val eventPublisher: ApplicationEventPublisher,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    private val handlersByKind: Map<String, BackgroundTaskHandler> =
        handlers.flatMap { handler -> handler.kinds.map { it.name to handler } }.toMap()

    /** Newest tasks first. Null filters mean any value. */
    fun findTasks(pagination: Pagination, kind: String?, status: BackgroundTaskStatus?): BackgroundTaskOverview {
        val page = repository.findPage(pagination, kind, status)
        val now = clock.instant()
        val links = page.records
            .groupBy { handlersByKind[it.kind] }
            .map { (handler, tasks) -> handler?.adminLinks(tasks).orEmpty() }
            .fold(emptyMap<String, List<BackgroundTaskLink>>()) { all, some -> all + some }
        val items = page.records.map { task ->
            BackgroundTaskOverviewItem(
                // Reason: errors are masked before they are stored, this protects also rows stored in another way.
                task = task.copy(lastError = task.lastError?.let(PersonalDataMasker::mask)),
                maxAttempts = handlersByKind[task.kind]?.retryPolicy?.maxAttempts,
                inProgress = task.status == BackgroundTaskStatus.PENDING && task.claimedUntil?.isAfter(now) == true,
                links = links[task.id].orEmpty()
            )
        }
        return BackgroundTaskOverview(ResultPage(items, page.pagination), (handlersByKind.keys + repository.findKinds()).sorted())
    }

    /**
     * Starts a failed task again with all attempts.
     * @return false when nothing was changed, because the task does not exist or is not failed any more
     */
    @Transactional
    fun restartFailed(taskId: String, adminId: String): Boolean {
        val task = repository.restartFailed(taskId, clock.instant()) ?: return false
        eventPublisher.publishEvent(BackgroundTaskAddedEvent())
        logger.info("Background task {} {} was started again by administrator {}", task.kind, task.key, adminId)
        return true
    }

    /**
     * Cancels a waiting or failed task.
     * @return false when nothing was changed, because the task does not exist, has ended or is being processed right now
     */
    @Transactional
    fun cancel(taskId: String, adminId: String): Boolean {
        val task = repository.cancelNotInProgress(taskId, clock.instant(), CANCEL_REASON) ?: return false
        handlersByKind[task.kind]?.onCancelledByAdmin(task)
        logger.info("Background task {} {} was cancelled by administrator {}", task.kind, task.key, adminId)
        return true
    }

    companion object {
        const val CANCEL_REASON = "Cancelled by administrator"
    }
}
