package org.xbery.artbeams.postpayment.repository

import org.jooq.DSLContext
import org.jooq.impl.DSL.max
import org.springframework.stereotype.Repository
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskStatus
import org.xbery.artbeams.jooq.schema.tables.references.BACKGROUND_TASKS
import org.xbery.artbeams.jooq.schema.tables.references.ORDERS
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.postpayment.domain.PostPaymentTask
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskType

/** Queries that join orders with their background tasks. */
@Repository
class PostPaymentTaskRepository(
    private val dsl: DSLContext
) {
    private val tasks = BACKGROUND_TASKS

    /** IDs and numbers of orders that are still paid and have a failed task, the newest failure first. */
    fun findPaidOrdersWithFailedTask(limit: Int): Map<String, String> = dsl
        .select(ORDERS.ID, ORDERS.ORDER_NUMBER)
        .from(tasks)
        .join(ORDERS)
        .on(tasks.OWNER_ID.eq(ORDERS.ID).and(tasks.OWNER_TYPE.eq(PostPaymentTask.OWNER_TYPE)))
        .where(tasks.STATUS.eq(BackgroundTaskStatus.FAILED.name))
        // Reason: an undelivered alert alone is not a problem of the order.
        .and(tasks.KIND.`in`(PostPaymentTaskType.entries.filter { it != PostPaymentTaskType.ADMIN_ALERT }.map { it.kind.name }))
        .and(ORDERS.STATE.`in`(OrderState.AFTER_PAYMENT_STATES))
        .groupBy(ORDERS.ID, ORDERS.ORDER_NUMBER)
        .orderBy(max(tasks.FINISHED_AT).desc())
        .limit(limit)
        .fetch()
        .associate { requireNotNull(it[ORDERS.ID]) to requireNotNull(it[ORDERS.ORDER_NUMBER]) }
}
