package org.xbery.artbeams.postpayment.repository

import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL.coalesce
import org.jooq.impl.DSL.excluded
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskStatus
import org.xbery.artbeams.jooq.schema.tables.records.PostPaymentTasksRecord
import org.xbery.artbeams.jooq.schema.tables.references.BACKGROUND_TASKS
import org.xbery.artbeams.jooq.schema.tables.references.POST_PAYMENT_TASKS
import org.xbery.artbeams.postpayment.domain.PostPaymentTask
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskType
import java.time.Instant

/** Moves tasks from the table of the previous application version. To be removed together with the table. */
@Repository
class OldPostPaymentTaskRepository(
    private val dsl: DSLContext
) {
    private val old = POST_PAYMENT_TASKS
    private val new = BACKGROUND_TASKS

    /**
     * Moves all tasks except those which the previous version is working on, they are moved after their lease ends.
     * @return number of moved tasks
     */
    @Transactional
    fun moveToBackgroundTasks(now: Instant): Int {
        val records = dsl
            .selectFrom(old)
            .where(old.CLAIMED_UNTIL.isNull.or(old.CLAIMED_UNTIL.le(now)))
            .orderBy(old.CREATED.asc())
            .forUpdate()
            .skipLocked()
            .fetch()
        records.forEach(::insert)
        if (records.isNotEmpty()) {
            dsl.deleteFrom(old).where(old.ID.`in`(records.map { it.id })).execute()
        }
        return records.size
    }

    private fun insert(record: PostPaymentTasksRecord) {
        val kind = PostPaymentTaskType.valueOf(requireNotNull(record.taskType)).kind
        val values = mapOf(
            new.STATUS to record.status,
            new.ATTEMPTS to record.attempts,
            new.NEXT_ATTEMPT_AT to record.nextAttemptAt,
            new.FINISHED_AT to record.finishedAt,
            new.LAST_ERROR to record.lastError
        )
        dsl
            .insertInto(new)
            .set(new.ID, record.id)
            .set(new.KIND, kind.name)
            .set(new.TASK_KEY, record.subjectId)
            .set(new.OWNER_TYPE, PostPaymentTask.OWNER_TYPE)
            .set(new.OWNER_ID, record.orderId)
            .set(new.PRIORITY, kind.priority)
            .set(new.CREATED, record.created)
            .set(values)
            .onConflict(new.KIND, new.TASK_KEY)
            .doUpdate()
            .set(values)
            .where(isOldTaskAddedLater().or(isOldTaskDoneLater()))
            .execute()
    }

    /** The previous version added the task again after the move, e.g. the administrator sent the e-mail again during the deploy. */
    private fun isOldTaskAddedLater(): Condition = new.STATUS
        .ne(BackgroundTaskStatus.PENDING.name)
        .and(excluded(new.STATUS).eq(BackgroundTaskStatus.PENDING.name))
        .and(excluded(new.CREATED).gt(new.FINISHED_AT))

    /** The previous version did the task after this version failed or planned it, so it must not be repeated. */
    private fun isOldTaskDoneLater(): Condition = new.STATUS
        .ne(BackgroundTaskStatus.DONE.name)
        .and(new.CLAIMED_UNTIL.isNull)
        .and(excluded(new.STATUS).eq(BackgroundTaskStatus.DONE.name))
        .and(excluded(new.FINISHED_AT).gt(coalesce(new.FINISHED_AT, new.CREATED)))
}
