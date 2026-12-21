package org.xbery.artbeams.emailworkflows.repository

import org.jooq.DSLContext
import org.jooq.impl.DSL.field
import org.jooq.impl.DSL.name
import org.jooq.impl.DSL.table
import org.springframework.stereotype.Repository
import org.xbery.artbeams.common.persistence.jooq.instantField
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowRun
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowRunInfo
import java.time.Instant

@Repository
class EmailWorkflowRunRepository(
    private val dsl: DSLContext
) {
    private val runs = table(name("email_workflow_runs"))
    private val id = field(name("email_workflow_runs", "id"), String::class.java)
    private val workflowId = field(name("email_workflow_runs", "workflow_id"), String::class.java)
    private val userId = field(name("email_workflow_runs", "user_id"), String::class.java)
    private val productId = field(name("email_workflow_runs", "product_id"), String::class.java)
    private val triggerKey = field(name("email_workflow_runs", "acquisition_id"), String::class.java)
    private val startedAt = instantField(name("email_workflow_runs", "started_at"))
    private val cancelledAt = instantField(name("email_workflow_runs", "cancelled_at"))
    private val cancelReason = field(name("email_workflow_runs", "cancel_reason"), String::class.java)
    private val unsubscribeToken = field(name("email_workflow_runs", "unsubscribe_token"), String::class.java)
    private val consentBasis = field(name("email_workflow_runs", "consent_basis"), String::class.java)

    private val products = table(name("products"))
    private val productsId = field(name("products", "id"), String::class.java)
    private val productTitle = field(name("products", "title"), String::class.java)

    /** Returns false when a run of the workflow with the same trigger key already exists. */
    fun createIfAbsent(run: EmailWorkflowRun, at: Instant): Boolean =
        dsl
            .insertInto(runs)
            .set(id, run.id)
            .set(workflowId, run.workflowId)
            .set(userId, run.userId)
            .set(productId, run.productId)
            .set(triggerKey, run.triggerKey)
            .set(startedAt, at)
            .set(unsubscribeToken, run.unsubscribeToken)
            .set(consentBasis, run.consentBasis.name)
            .onConflict(workflowId, triggerKey)
            .doNothing()
            .execute() == 1

    fun findByUnsubscribeToken(token: String): EmailWorkflowRunInfo? = dsl
        .select(id, productTitle, cancelledAt)
        .from(runs)
        .leftJoin(products)
        .on(productId.eq(productsId))
        .where(unsubscribeToken.eq(token))
        .fetchOne { EmailWorkflowRunInfo(it[id]!!, it[productTitle].orEmpty(), it[cancelledAt] != null) }

    fun findActiveRunIds(user: String, product: String): List<String> = dsl
        .select(id)
        .from(runs)
        .where(userId.eq(user).and(productId.eq(product)).and(cancelledAt.isNull))
        .fetch(id)
        .filterNotNull()

    /** Returns false when the run is unknown or already cancelled. */
    fun cancel(runId: String, at: Instant, reason: String): Boolean = dsl
        .update(runs)
        .set(cancelledAt, at)
        .set(cancelReason, reason.take(200))
        .where(id.eq(runId).and(cancelledAt.isNull))
        .execute() == 1
}
