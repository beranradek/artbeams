package org.xbery.artbeams.emailworkflows.repository

import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL.count
import org.jooq.impl.DSL.field
import org.jooq.impl.DSL.name
import org.jooq.impl.DSL.table
import org.jooq.impl.SQLDataType
import org.springframework.stereotype.Repository
import org.xbery.artbeams.common.persistence.jooq.instantField
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskKind
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskStatus
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesDeliveryOrigin
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesStart
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesTasks
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowConsentBasis
import org.xbery.artbeams.emailworkflows.domain.FailedEmailSeriesDeliveries
import org.xbery.artbeams.emailworkflows.domain.PendingEmailWorkflowDelivery
import org.xbery.artbeams.jooq.schema.tables.references.BACKGROUND_TASKS
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

@Repository
class EmailWorkflowDeliveryRepository(
    private val dsl: DSLContext
) {
    private val tasks = BACKGROUND_TASKS
    private val deliveries = table(name("email_workflow_deliveries"))
    private val deliveryId = field(name("email_workflow_deliveries", "id"), String::class.java)
    private val deliveryRunId = field(name("email_workflow_deliveries", "run_id"), String::class.java)
    private val stepId = field(name("email_workflow_deliveries", "step_id"), String::class.java)
    private val templateId = field(name("email_workflow_deliveries", "template_id"), String::class.java)
    private val scheduledAt = instantField(name("email_workflow_deliveries", "scheduled_at"))
    private val sentAt = instantField(name("email_workflow_deliveries", "sent_at"))
    private val cancelledAt = instantField(name("email_workflow_deliveries", "cancelled_at"))
    private val lastError = field(name("email_workflow_deliveries", "last_error"), String::class.java)
    private val deliverySendTime = field(name("email_workflow_deliveries", "send_time"), SQLDataType.LOCALTIME)
    private val deliveryTimeZone = field(name("email_workflow_deliveries", "time_zone"), String::class.java)

    private val workflows = table(name("email_workflows"))
    private val workflowId = field(name("email_workflows", "id"), String::class.java)
    private val workflowName = field(name("email_workflows", "name"), String::class.java)
    private val runWorkflowId = field(name("email_workflow_runs", "workflow_id"), String::class.java)
    private val runs = table(name("email_workflow_runs"))
    private val users = table(name("users"))
    private val products = table(name("products"))
    private val templates = table(name("email_templates"))
    private val workflowRunId = field(name("email_workflow_runs", "id"), String::class.java)
    private val runUserId = field(name("email_workflow_runs", "user_id"), String::class.java)
    private val runProductId = field(name("email_workflow_runs", "product_id"), String::class.java)
    private val runCancelledAt = instantField(name("email_workflow_runs", "cancelled_at"))
    private val runUnsubscribeToken = field(name("email_workflow_runs", "unsubscribe_token"), String::class.java)
    private val runConsentBasis = field(name("email_workflow_runs", "consent_basis"), String::class.java)
    private val userId = field(name("users", "id"), String::class.java)
    private val userLogin = field(name("users", "login"), String::class.java)
    private val userEmail = field(name("users", "email"), String::class.java)
    private val firstName = field(name("users", "first_name"), String::class.java)
    private val lastName = field(name("users", "last_name"), String::class.java)
    private val productId = field(name("products", "id"), String::class.java)
    private val productTitle = field(name("products", "title"), String::class.java)
    private val emailTemplateId = field(name("email_templates", "id"), String::class.java)
    private val templateKey = field(name("email_templates", "template_key"), String::class.java)

    /** Adds a delivery of a new run. When to send it says its background task. Returns the delivery ID. */
    fun append(run: String, step: String, template: String, dueAt: Instant, sendTime: LocalTime?, zone: ZoneId): String {
        val id = UUID.randomUUID().toString()
        dsl
            .insertInto(deliveries)
            .set(deliveryId, id)
            .set(deliveryRunId, run)
            .set(stepId, step)
            .set(templateId, template)
            .set(scheduledAt, dueAt)
            .set(deliverySendTime, sendTime)
            .set(deliveryTimeZone, zone.id)
            .execute()
        return id
    }

    /** Returns null when the delivery was sent, cancelled or does not exist. */
    fun findPending(id: String): PendingEmailWorkflowDelivery? = dsl
        .select(
            deliveryId,
            userEmail,
            userLogin,
            templateKey,
            firstName,
            lastName,
            productTitle,
            runUnsubscribeToken,
            runConsentBasis,
            deliverySendTime,
            deliveryTimeZone
        ).from(deliveries)
        .join(runs)
        .on(deliveryRunId.eq(workflowRunId))
        .leftJoin(users)
        .on(runUserId.eq(userId))
        .leftJoin(products)
        .on(runProductId.eq(productId))
        .join(templates)
        .on(templateId.eq(emailTemplateId))
        .where(deliveryId.eq(id).and(isPending()).and(runCancelledAt.isNull))
        .fetchOne { record ->
            PendingEmailWorkflowDelivery(
                id = record[deliveryId]!!,
                recipientEmail = record[userEmail],
                recipientLogin = record[userLogin],
                templateKey = record[templateKey]!!,
                firstName = record[firstName].orEmpty(),
                lastName = record[lastName].orEmpty(),
                productTitle = record[productTitle].orEmpty(),
                unsubscribeToken = record[runUnsubscribeToken]!!,
                sendTime = record[deliverySendTime],
                timeZone = record[deliveryTimeZone]?.let(ZoneId::of),
                consentBasis = EmailWorkflowConsentBasis.valueOf(record[runConsentBasis]!!)
            )
        }

    /** Series, template and recipient of deliveries by the delivery ID. */
    fun findOrigins(ids: Collection<String>): Map<String, EmailSeriesDeliveryOrigin> = dsl
        .select(deliveryId, workflowId, workflowName, templateKey, runUserId)
        .from(deliveries)
        .join(runs)
        .on(deliveryRunId.eq(workflowRunId))
        .join(workflows)
        .on(runWorkflowId.eq(workflowId))
        .join(templates)
        .on(templateId.eq(emailTemplateId))
        .where(deliveryId.`in`(ids))
        .fetch {
            it[deliveryId]!! to EmailSeriesDeliveryOrigin(it[workflowId]!!, it[workflowName]!!, it[templateKey]!!, it[runUserId]!!)
        }.toMap()

    fun isSent(id: String): Boolean = dsl.fetchExists(dsl.selectOne().from(deliveries).where(deliveryId.eq(id).and(sentAt.isNotNull)))

    fun markSent(id: String, at: Instant) {
        dsl
            .update(deliveries)
            .set(sentAt, at)
            .set(lastError, null as String?)
            .where(deliveryId.eq(id).and(isPending()))
            .execute()
    }

    fun cancel(id: String, at: Instant, reason: String) {
        cancelWhere(deliveryId.eq(id), at, reason)
    }

    /** Cancels all deliveries of the run that were not sent yet. */
    fun cancelPendingOfRun(runId: String, at: Instant, reason: String): Int = cancelWhere(deliveryRunId.eq(runId), at, reason)

    private fun cancelWhere(condition: Condition, at: Instant, reason: String): Int = dsl
        .update(deliveries)
        .set(cancelledAt, at)
        .set(lastError, reason.take(1000))
        .where(condition.and(isPending()))
        .execute()

    private fun isPending(): Condition = sentAt.isNull.and(cancelledAt.isNull)

    /** Starts of series given up in the period that nobody has solved yet, grouped by the product and reason. */
    fun findFinallyFailedStarts(from: Instant, to: Instant): List<FailedEmailSeriesDeliveries> = dsl
        .select(tasks.TASK_KEY, tasks.LAST_ERROR)
        .from(tasks)
        .where(isFailedIn(EmailSeriesTasks.START, from, to))
        .fetch { EmailSeriesStart.productIdOf(it[tasks.TASK_KEY]!!) to it[tasks.LAST_ERROR].orEmpty() }
        .groupingBy { it }
        .eachCount()
        .map { (failure, count) ->
            val (product, reason) = failure
            val title = dsl
                .select(productTitle)
                .from(products)
                .where(productId.eq(product))
                .fetchOne(productTitle)
            FailedEmailSeriesDeliveries(title.orEmpty(), null, null, reason, count)
        }

    private fun isFailedIn(kind: BackgroundTaskKind, from: Instant, to: Instant): Condition = tasks.KIND
        .eq(kind.name)
        .and(tasks.STATUS.eq(BackgroundTaskStatus.FAILED.name))
        .and(tasks.FINISHED_AT.ge(from))
        .and(tasks.FINISHED_AT.lt(to))

    /** Deliveries given up in the period that nobody has solved yet, grouped by the e-mail and reason. */
    fun findFinallyFailed(from: Instant, to: Instant): List<FailedEmailSeriesDeliveries> = dsl
        .select(productTitle, workflowName, templateKey, tasks.LAST_ERROR, count())
        .from(tasks)
        .join(deliveries)
        .on(deliveryId.eq(tasks.TASK_KEY))
        .join(runs)
        .on(deliveryRunId.eq(workflowRunId))
        .join(workflows)
        .on(runWorkflowId.eq(workflowId))
        .leftJoin(products)
        .on(runProductId.eq(productId))
        .join(templates)
        .on(templateId.eq(emailTemplateId))
        .where(isFailedIn(EmailSeriesTasks.DELIVERY, from, to))
        .groupBy(productTitle, workflowName, templateKey, tasks.LAST_ERROR)
        .orderBy(count().desc(), productTitle, workflowName, templateKey)
        .fetch {
            FailedEmailSeriesDeliveries(
                it[productTitle].orEmpty(),
                it[workflowName].orEmpty(),
                it[templateKey].orEmpty(),
                it[tasks.LAST_ERROR].orEmpty(),
                it[count()]
            )
        }
}
