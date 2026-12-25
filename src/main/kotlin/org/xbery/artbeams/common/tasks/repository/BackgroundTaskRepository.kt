package org.xbery.artbeams.common.tasks.repository

import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.overview.ResultPage
import org.xbery.artbeams.common.tasks.domain.BackgroundTask
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskKind
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskOwner
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskStatus
import org.xbery.artbeams.jooq.schema.tables.records.BackgroundTasksRecord
import org.xbery.artbeams.jooq.schema.tables.references.BACKGROUND_TASKS
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Shared queue of background tasks. All methods take part in the transaction of the caller. */
@Repository
class BackgroundTaskRepository(
    private val dsl: DSLContext
) {
    private val tasks = BACKGROUND_TASKS

    /** Appended to the reason of a cancellation, so the cause of a failure is not lost. */
    private val previousError = DSL.coalesce(DSL.concat(DSL.value(". Last error: "), tasks.LAST_ERROR), "")

    /**
     * Adds a new task. An existing one is started again only when it ended without success, so a finished task is never repeated.
     * @return false when nothing was changed
     */
    fun addOrReopen(kind: BackgroundTaskKind, key: String, owner: BackgroundTaskOwner?, now: Instant, firstAttemptAt: Instant = now): Boolean =
        upsertPending(
            kind,
            key,
            owner,
            now,
            firstAttemptAt,
            tasks.STATUS.`in`(BackgroundTaskStatus.FAILED.name, BackgroundTaskStatus.CANCELLED.name)
        )

    /**
     * Starts the task again with all attempts, also when it is already done.
     * @return false when nothing was changed, because the task is being processed right now or was done after [notDoneAfter]
     */
    fun restart(kind: BackgroundTaskKind, key: String, owner: BackgroundTaskOwner?, now: Instant, notDoneAfter: Instant): Boolean =
        upsertPending(
            kind,
            key,
            owner,
            now,
            now,
            tasks.CLAIMED_UNTIL.isNull
                .or(tasks.CLAIMED_UNTIL.le(now))
                .and(tasks.STATUS.ne(BackgroundTaskStatus.DONE.name).or(tasks.FINISHED_AT.le(notDoneAfter)))
        )

    private fun upsertPending(
        kind: BackgroundTaskKind,
        key: String,
        owner: BackgroundTaskOwner?,
        now: Instant,
        firstAttemptAt: Instant,
        updateWhen: Condition
    ): Boolean = dsl
        .insertInto(tasks)
        .set(tasks.ID, UUID.randomUUID().toString())
        .set(tasks.KIND, kind.name)
        .set(tasks.TASK_KEY, key)
        .set(tasks.OWNER_TYPE, owner?.type)
        .set(tasks.OWNER_ID, owner?.id)
        .set(tasks.PRIORITY, kind.priority)
        .set(tasks.STATUS, BackgroundTaskStatus.PENDING.name)
        .set(tasks.ATTEMPTS, 0)
        .set(tasks.CREATED, now)
        .set(tasks.NEXT_ATTEMPT_AT, firstAttemptAt)
        .onConflict(tasks.KIND, tasks.TASK_KEY)
        .doUpdate()
        .set(tasks.STATUS, BackgroundTaskStatus.PENDING.name)
        .set(tasks.ATTEMPTS, 0)
        .set(tasks.NEXT_ATTEMPT_AT, firstAttemptAt)
        .set(tasks.CLAIMED_UNTIL, null as Instant?)
        .set(tasks.FINISHED_AT, null as Instant?)
        .set(tasks.LAST_ERROR, null as String?)
        .where(updateWhen)
        .execute() == 1

    /**
     * Claims the due task with the highest priority that waits longest, before its handler is called. No other thread or
     * application instance gets it until [leaseUntil]; after a crash it is taken over then. The attempt is counted already here.
     *
     * @param kinds kinds known to this application version. Reason: during a deploy or after a rollback the queue can contain
     * tasks of another version, they wait for it.
     */
    @Transactional
    fun claimNext(kinds: Collection<String>, now: Instant, leaseUntil: Instant): BackgroundTask? {
        val record = dsl
            .selectFrom(tasks)
            .where(
                tasks.STATUS
                    .eq(BackgroundTaskStatus.PENDING.name)
                    .and(tasks.NEXT_ATTEMPT_AT.le(now))
                    .and(tasks.KIND.`in`(kinds))
            ).orderBy(tasks.PRIORITY.desc(), tasks.NEXT_ATTEMPT_AT.asc())
            .limit(1)
            .forUpdate()
            .skipLocked()
            .fetchOne() ?: return null
        // Reason: the lease end identifies the claim in isClaimedBy(), PostgreSQL stores microseconds only.
        val claimedUntil = leaseUntil.truncatedTo(ChronoUnit.MICROS)
        val attempts = requireNotNull(record.attempts) + 1
        dsl
            .update(tasks)
            .set(tasks.ATTEMPTS, attempts)
            .set(tasks.NEXT_ATTEMPT_AT, claimedUntil)
            .set(tasks.CLAIMED_UNTIL, claimedUntil)
            .where(tasks.ID.eq(record.id))
            .execute()
        return toTask(record).copy(attempts = attempts, nextAttemptAt = claimedUntil, claimedUntil = claimedUntil)
    }

    /** Ends the claimed task. Returns false when the claim is not valid any more (another instance took the task over). */
    fun finish(task: BackgroundTask, status: BackgroundTaskStatus, at: Instant, error: String? = null): Boolean = dsl
        .update(tasks)
        .set(tasks.STATUS, status.name)
        .set(tasks.FINISHED_AT, at)
        .set(tasks.NEXT_ATTEMPT_AT, null as Instant?)
        .set(tasks.CLAIMED_UNTIL, null as Instant?)
        .set(tasks.LAST_ERROR, error?.take(LAST_ERROR_MAX_LENGTH))
        .where(isClaimedBy(task))
        .execute() == 1

    /** Returns the claimed task to the queue after a failure. Returns false when the claim is not valid any more. */
    fun retryAt(task: BackgroundTask, at: Instant, error: String): Boolean = dsl
        .update(tasks)
        .set(tasks.NEXT_ATTEMPT_AT, at)
        .set(tasks.CLAIMED_UNTIL, null as Instant?)
        .set(tasks.LAST_ERROR, error.take(LAST_ERROR_MAX_LENGTH))
        .where(isClaimedBy(task))
        .execute() == 1

    /** Returns the claimed task to the queue without counting the attempt. Returns false when the claim is not valid any more. */
    fun postpone(task: BackgroundTask, at: Instant): Boolean = dsl
        .update(tasks)
        .set(tasks.NEXT_ATTEMPT_AT, at)
        .set(tasks.CLAIMED_UNTIL, null as Instant?)
        .set(tasks.ATTEMPTS, task.attempts - 1)
        .where(isClaimedBy(task))
        .execute() == 1

    fun findByOwners(ownerType: String, ownerIds: Collection<String>): List<BackgroundTask> =
        if (ownerIds.isEmpty()) {
            emptyList()
        } else {
            dsl
                .selectFrom(tasks)
                .where(tasks.OWNER_TYPE.eq(ownerType).and(tasks.OWNER_ID.`in`(ownerIds)))
                .orderBy(tasks.CREATED.asc(), tasks.KIND.asc())
                .fetch(::toTask)
        }

    /** Cancels waiting and failed tasks of the owner. A result of a task that is being processed right now is ignored. */
    fun cancelByOwner(owner: BackgroundTaskOwner, at: Instant, reason: String): Int = dsl
        .update(tasks)
        .set(tasks.STATUS, BackgroundTaskStatus.CANCELLED.name)
        .set(tasks.FINISHED_AT, at)
        .set(tasks.NEXT_ATTEMPT_AT, null as Instant?)
        .set(tasks.CLAIMED_UNTIL, null as Instant?)
        .set(tasks.LAST_ERROR, reason.take(LAST_ERROR_MAX_LENGTH))
        .where(tasks.OWNER_TYPE.eq(owner.type).and(tasks.OWNER_ID.eq(owner.id)))
        .and(tasks.STATUS.`in`(BackgroundTaskStatus.PENDING.name, BackgroundTaskStatus.FAILED.name))
        .execute()

    fun deleteByOwner(owner: BackgroundTaskOwner): Int = dsl
        .deleteFrom(tasks)
        .where(tasks.OWNER_TYPE.eq(owner.type).and(tasks.OWNER_ID.eq(owner.id)))
        .execute()

    /** Deletes done and cancelled tasks. Failed tasks stay until somebody solves them. */
    fun deleteFinishedBefore(time: Instant): Int = dsl
        .deleteFrom(tasks)
        .where(tasks.STATUS.`in`(BackgroundTaskStatus.DONE.name, BackgroundTaskStatus.CANCELLED.name).and(tasks.FINISHED_AT.lt(time)))
        .execute()

    /** Newest tasks first. Null filters mean any value. */
    fun findPage(pagination: Pagination, kind: String?, status: BackgroundTaskStatus?): ResultPage<BackgroundTask> {
        val filter = listOfNotNull(kind?.let(tasks.KIND::eq), status?.let { tasks.STATUS.eq(it.name) })
        val records = dsl
            .selectFrom(tasks)
            .where(filter)
            .orderBy(tasks.CREATED.desc(), tasks.ID.asc())
            .limit(pagination.limit)
            .offset(pagination.offset)
            .fetch(::toTask)
        return ResultPage(records, pagination.withTotalCount(dsl.fetchCount(tasks, filter).toLong()))
    }

    /** Kinds of all stored tasks, also of other application versions. */
    fun findKinds(): List<String> = dsl.selectDistinct(tasks.KIND).from(tasks).fetch { requireNotNull(it.value1()) }

    /** Starts a failed task again with all attempts. Returns null when the task is not failed. */
    fun restartFailed(id: String, now: Instant): BackgroundTask? = dsl
        .update(tasks)
        .set(tasks.STATUS, BackgroundTaskStatus.PENDING.name)
        .set(tasks.ATTEMPTS, 0)
        .set(tasks.NEXT_ATTEMPT_AT, now)
        .set(tasks.CLAIMED_UNTIL, null as Instant?)
        .set(tasks.FINISHED_AT, null as Instant?)
        .set(tasks.LAST_ERROR, null as String?)
        .where(tasks.ID.eq(id).and(tasks.STATUS.eq(BackgroundTaskStatus.FAILED.name)))
        .returning()
        .fetchOne(::toTask)

    /** Cancels a waiting or failed task. Returns null when the task has ended in another way or is being processed right now. */
    fun cancelNotInProgress(id: String, at: Instant, reason: String): BackgroundTask? = dsl
        .update(tasks)
        .set(tasks.STATUS, BackgroundTaskStatus.CANCELLED.name)
        .set(tasks.FINISHED_AT, at)
        .set(tasks.NEXT_ATTEMPT_AT, null as Instant?)
        .set(tasks.CLAIMED_UNTIL, null as Instant?)
        .set(tasks.LAST_ERROR, DSL.left(DSL.concat(DSL.value(reason), previousError), LAST_ERROR_MAX_LENGTH))
        .where(tasks.ID.eq(id))
        .and(tasks.STATUS.`in`(BackgroundTaskStatus.PENDING.name, BackgroundTaskStatus.FAILED.name))
        .and(tasks.CLAIMED_UNTIL.isNull.or(tasks.CLAIMED_UNTIL.le(at)))
        .returning()
        .fetchOne(::toTask)

    private fun isClaimedBy(task: BackgroundTask): Condition = tasks.ID
        .eq(task.id)
        .and(tasks.STATUS.eq(BackgroundTaskStatus.PENDING.name))
        .and(tasks.CLAIMED_UNTIL.eq(task.claimedUntil))

    private fun toTask(record: BackgroundTasksRecord) = BackgroundTask(
        id = requireNotNull(record.id),
        kind = requireNotNull(record.kind),
        key = requireNotNull(record.taskKey),
        owner = record.ownerType?.let { BackgroundTaskOwner(it, requireNotNull(record.ownerId)) },
        status = BackgroundTaskStatus.valueOf(requireNotNull(record.status)),
        attempts = requireNotNull(record.attempts),
        created = record.created,
        nextAttemptAt = record.nextAttemptAt,
        claimedUntil = record.claimedUntil,
        finishedAt = record.finishedAt,
        lastError = record.lastError
    )

    companion object {
        private const val LAST_ERROR_MAX_LENGTH = 500
    }
}
