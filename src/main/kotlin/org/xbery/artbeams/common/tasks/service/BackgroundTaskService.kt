package org.xbery.artbeams.common.tasks.service

import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.xbery.artbeams.common.tasks.domain.BackgroundTask
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskKind
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskOwner
import org.xbery.artbeams.common.tasks.repository.BackgroundTaskRepository
import java.time.Clock
import java.time.Instant

/** Published when a new task can be processed at once. */
class BackgroundTaskAddedEvent

/**
 * Queue of background tasks for features. Methods take part in the transaction of the caller: call them in the transaction that
 * changes the business data, then either both changes are saved or none. Processing starts after the commit.
 */
@Service
class BackgroundTaskService(
    private val repository: BackgroundTaskRepository,
    private val eventPublisher: ApplicationEventPublisher,
    private val clock: Clock
) {
    /**
     * Adds a task, or starts the existing one with the same kind and key again when it failed or was cancelled.
     * @return false when nothing was changed, because the task already waits or is done
     */
    fun addOrReopen(kind: BackgroundTaskKind, key: String, owner: BackgroundTaskOwner? = null, firstAttemptAt: Instant? = null): Boolean {
        val now = clock.instant()
        val added = repository.addOrReopen(kind, key, owner, now, firstAttemptAt ?: now)
        if (added && (firstAttemptAt == null || firstAttemptAt <= now)) eventPublisher.publishEvent(BackgroundTaskAddedEvent())
        return added
    }

    /**
     * Starts the task again with all attempts, also when it is already done. Adds it when it does not exist.
     * @return false when nothing was changed, because the task is being processed right now or was done after [notDoneAfter]
     */
    fun restart(kind: BackgroundTaskKind, key: String, owner: BackgroundTaskOwner?, notDoneAfter: Instant): Boolean {
        val restarted = repository.restart(kind, key, owner, clock.instant(), notDoneAfter)
        if (restarted) eventPublisher.publishEvent(BackgroundTaskAddedEvent())
        return restarted
    }

    fun findByOwners(ownerType: String, ownerIds: Collection<String>): List<BackgroundTask> = repository.findByOwners(ownerType, ownerIds)

    /** Cancels waiting and failed tasks of the owner, e.g. after a refund. The reason must not contain personal data. */
    fun cancelByOwner(owner: BackgroundTaskOwner, reason: String): Int = repository.cancelByOwner(owner, clock.instant(), reason)

    /** Call it in the transaction that deletes the owner. */
    fun deleteByOwner(owner: BackgroundTaskOwner): Int = repository.deleteByOwner(owner)
}
