package org.xbery.artbeams.emailworkflows.repository

import org.jooq.DSLContext
import org.jooq.impl.DSL.field
import org.jooq.impl.DSL.name
import org.jooq.impl.DSL.splitPart
import org.jooq.impl.DSL.table
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import org.xbery.artbeams.common.persistence.jooq.instantField
import org.xbery.artbeams.common.tasks.repository.BackgroundTaskRepository
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesTasks
import java.time.Instant

/**
 * Adds background tasks for deliveries planned by the previous application version, which used the column next_attempt_at.
 * To be removed together with the column.
 */
@Repository
class OldEmailWorkflowDeliveryRepository(
    private val dsl: DSLContext,
    private val tasks: BackgroundTaskRepository
) {
    private val deliveries = table(name("email_workflow_deliveries"))
    private val id = field(name("id"), String::class.java)
    private val runId = field(name("run_id"), String::class.java)
    private val sentAt = instantField(name("sent_at"))
    private val cancelledAt = instantField(name("cancelled_at"))
    private val lastError = field(name("last_error"), String::class.java)
    private val nextAttemptAt = instantField(name("next_attempt_at"))

    /** @return number of moved deliveries, at most [limit] */
    @Transactional
    fun moveToBackgroundTasks(now: Instant, limit: Int): Int {
        val planned = dsl
            .select(id, runId, nextAttemptAt)
            .from(deliveries)
            .where(sentAt.isNull.and(cancelledAt.isNull).and(nextAttemptAt.isNotNull))
            .orderBy(nextAttemptAt.asc())
            .limit(limit)
            .forUpdate()
            .skipLocked()
            .fetch()
        planned.forEach {
            // Reason: when the previous version is sending the e-mail right now, the time is the end of its lease. The task then waits and
            // finds the delivery sent.
            tasks.addOrReopen(EmailSeriesTasks.DELIVERY, it[id]!!, EmailSeriesTasks.ownerOfRun(it[runId]!!), now, it[nextAttemptAt]!!)
        }
        if (planned.isNotEmpty()) {
            // Reason: the previous version does not send a delivery without this time.
            dsl
                .update(deliveries)
                .set(nextAttemptAt, null as Instant?)
                // Reason: the previous version stored raw errors, which can contain the address of the customer.
                .set(lastError, null as String?)
                .where(id.`in`(planned.map { it[id] }))
                .execute()
        }
        return planned.size
    }

    /**
     * Removes raw errors, which can contain the address of the customer, from deliveries that the previous version gave up.
     * The number of attempts before the first colon stays.
     */
    fun removeRawErrors(): Int = dsl
        .update(deliveries)
        .set(lastError, splitPart(lastError, ":", 1))
        .where(lastError.like("Delivery failed after % attempts: %"))
        .execute()
}
