package org.xbery.artbeams.postpayment.repository

import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL.max
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import org.xbery.artbeams.jooq.schema.tables.records.PostPaymentTasksRecord
import org.xbery.artbeams.jooq.schema.tables.references.ORDERS
import org.xbery.artbeams.jooq.schema.tables.references.POST_PAYMENT_TASKS
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.postpayment.domain.PostPaymentTask
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskStatus
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskType
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Outbox of steps that follow a payment. */
@Repository
class PostPaymentTaskRepository(
    private val dsl: DSLContext
) {
    private val tasks = POST_PAYMENT_TASKS

    /**
     * Adds a new task. An existing one is started again only when it ended without success (e.g. the order was cancelled
     * and paid again), so a finished step is never repeated.
     */
    fun addOrReopen(orderId: String, type: PostPaymentTaskType, subjectId: String, now: Instant) {
        upsertPending(orderId, type, subjectId, now, tasks.STATUS.`in`(PostPaymentTaskStatus.FAILED.name, PostPaymentTaskStatus.CANCELLED.name))
    }

    /**
     * Starts the task again with all attempts, also when it is already done.
     * @return false when nothing was changed, because the task is being processed right now or was done after [notDoneAfter]
     */
    fun restart(orderId: String, type: PostPaymentTaskType, subjectId: String, now: Instant, notDoneAfter: Instant): Boolean =
        upsertPending(
            orderId,
            type,
            subjectId,
            now,
            tasks.CLAIMED_UNTIL.isNull
                .or(tasks.CLAIMED_UNTIL.le(now))
                .and(tasks.STATUS.ne(PostPaymentTaskStatus.DONE.name).or(tasks.FINISHED_AT.le(notDoneAfter)))
        )

    private fun upsertPending(orderId: String, type: PostPaymentTaskType, subjectId: String, now: Instant, updateWhen: Condition): Boolean =
        dsl
            .insertInto(tasks)
            .set(tasks.ID, UUID.randomUUID().toString())
            .set(tasks.ORDER_ID, orderId)
            .set(tasks.TASK_TYPE, type.name)
            .set(tasks.SUBJECT_ID, subjectId)
            .set(tasks.STATUS, PostPaymentTaskStatus.PENDING.name)
            .set(tasks.ATTEMPTS, 0)
            .set(tasks.CREATED, now)
            .set(tasks.NEXT_ATTEMPT_AT, now)
            .onConflict(tasks.TASK_TYPE, tasks.SUBJECT_ID)
            .doUpdate()
            .set(tasks.STATUS, PostPaymentTaskStatus.PENDING.name)
            .set(tasks.ATTEMPTS, 0)
            .set(tasks.NEXT_ATTEMPT_AT, now)
            .set(tasks.CLAIMED_UNTIL, null as Instant?)
            .set(tasks.FINISHED_AT, null as Instant?)
            .set(tasks.LAST_ERROR, null as String?)
            .where(updateWhen)
            .execute() == 1

    /**
     * Claims the task that waits longest, before the external service is called. No other thread or application instance
     * gets it until [leaseUntil]; after a crash it is taken over then. The attempt is counted already here.
     */
    @Transactional
    fun claimNext(now: Instant, leaseUntil: Instant): PostPaymentTask? {
        val record = dsl
            .selectFrom(tasks)
            .where(tasks.STATUS.eq(PostPaymentTaskStatus.PENDING.name).and(tasks.NEXT_ATTEMPT_AT.le(now)))
            .orderBy(tasks.NEXT_ATTEMPT_AT.asc())
            .limit(1)
            .forUpdate()
            .skipLocked()
            .fetchOne() ?: return null
        // Reason: the lease end identifies the claim in finish() and retryAt(), PostgreSQL stores microseconds only.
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
    fun finish(task: PostPaymentTask, status: PostPaymentTaskStatus, at: Instant, error: String? = null): Boolean = dsl
        .update(tasks)
        .set(tasks.STATUS, status.name)
        .set(tasks.FINISHED_AT, at)
        .set(tasks.NEXT_ATTEMPT_AT, null as Instant?)
        .set(tasks.CLAIMED_UNTIL, null as Instant?)
        .set(tasks.LAST_ERROR, error?.take(LAST_ERROR_MAX_LENGTH))
        .where(isClaimedBy(task))
        .execute() == 1

    /** Returns the claimed task to the queue. Returns false when the claim is not valid any more. */
    fun retryAt(task: PostPaymentTask, at: Instant, error: String): Boolean = dsl
        .update(tasks)
        .set(tasks.NEXT_ATTEMPT_AT, at)
        .set(tasks.CLAIMED_UNTIL, null as Instant?)
        .set(tasks.LAST_ERROR, error.take(LAST_ERROR_MAX_LENGTH))
        .where(isClaimedBy(task))
        .execute() == 1

    fun findByOrderIds(orderIds: Collection<String>): List<PostPaymentTask> =
        if (orderIds.isEmpty()) {
            emptyList()
        } else {
            dsl
                .selectFrom(tasks)
                .where(tasks.ORDER_ID.`in`(orderIds))
                .orderBy(tasks.CREATED.asc(), tasks.TASK_TYPE.asc())
                .fetch(::toTask)
        }

    /** IDs and numbers of orders that are still paid and have a failed task, the newest failure first. */
    fun findPaidOrdersWithFailedTask(limit: Int): Map<String, String> = dsl
        .select(ORDERS.ID, ORDERS.ORDER_NUMBER)
        .from(tasks)
        .join(ORDERS)
        .on(tasks.ORDER_ID.eq(ORDERS.ID))
        .where(tasks.STATUS.eq(PostPaymentTaskStatus.FAILED.name))
        // Reason: an undelivered alert alone is not a problem of the order.
        .and(tasks.TASK_TYPE.ne(PostPaymentTaskType.ADMIN_ALERT.name))
        .and(ORDERS.STATE.`in`(OrderState.AFTER_PAYMENT_STATES))
        .groupBy(ORDERS.ID, ORDERS.ORDER_NUMBER)
        .orderBy(max(tasks.FINISHED_AT).desc())
        .limit(limit)
        .fetch()
        .associate { requireNotNull(it[ORDERS.ID]) to requireNotNull(it[ORDERS.ORDER_NUMBER]) }

    private fun isClaimedBy(task: PostPaymentTask): Condition = tasks.ID
        .eq(task.id)
        .and(tasks.STATUS.eq(PostPaymentTaskStatus.PENDING.name))
        .and(tasks.CLAIMED_UNTIL.eq(task.claimedUntil))

    private fun toTask(record: PostPaymentTasksRecord) = PostPaymentTask(
        id = requireNotNull(record.id),
        orderId = requireNotNull(record.orderId),
        type = PostPaymentTaskType.valueOf(requireNotNull(record.taskType)),
        subjectId = requireNotNull(record.subjectId),
        status = PostPaymentTaskStatus.valueOf(requireNotNull(record.status)),
        attempts = requireNotNull(record.attempts),
        nextAttemptAt = record.nextAttemptAt,
        claimedUntil = record.claimedUntil,
        finishedAt = record.finishedAt,
        lastError = record.lastError
    )

    companion object {
        private const val LAST_ERROR_MAX_LENGTH = 500
    }
}
