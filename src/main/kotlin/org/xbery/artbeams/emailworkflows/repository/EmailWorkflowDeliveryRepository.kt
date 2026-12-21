package org.xbery.artbeams.emailworkflows.repository

import org.jooq.DSLContext
import org.jooq.impl.DSL.field
import org.jooq.impl.DSL.name
import org.jooq.impl.DSL.table
import org.jooq.impl.SQLDataType
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import org.xbery.artbeams.common.persistence.jooq.instantField
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowConsentBasis
import org.xbery.artbeams.emailworkflows.domain.PendingEmailWorkflowDelivery
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

@Repository
class EmailWorkflowDeliveryRepository(
    private val dsl: DSLContext
) {
    private val deliveries = table(name("email_workflow_deliveries"))
    private val deliveryId = field(name("email_workflow_deliveries", "id"), String::class.java)
    private val deliveryRunId = field(name("email_workflow_deliveries", "run_id"), String::class.java)
    private val stepId = field(name("email_workflow_deliveries", "step_id"), String::class.java)
    private val templateId = field(name("email_workflow_deliveries", "template_id"), String::class.java)
    private val scheduledAt = instantField(name("email_workflow_deliveries", "scheduled_at"))
    private val sentAt = instantField(name("email_workflow_deliveries", "sent_at"))
    private val cancelledAt = instantField(name("email_workflow_deliveries", "cancelled_at"))
    private val attempts = field(name("email_workflow_deliveries", "attempts"), Int::class.java)
    private val nextAttemptAt = instantField(name("email_workflow_deliveries", "next_attempt_at"))
    private val lastError = field(name("email_workflow_deliveries", "last_error"), String::class.java)
    private val deliverySendTime = field(name("email_workflow_deliveries", "send_time"), SQLDataType.LOCALTIME)
    private val deliveryTimeZone = field(name("email_workflow_deliveries", "time_zone"), String::class.java)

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

    fun append(run: String, step: String, template: String, dueAt: Instant, sendTime: LocalTime?, zone: ZoneId) {
        dsl
            .insertInto(deliveries)
            .set(deliveryId, UUID.randomUUID().toString())
            .set(deliveryRunId, run)
            .set(stepId, step)
            .set(templateId, template)
            .set(scheduledAt, dueAt)
            .set(nextAttemptAt, dueAt)
            .set(deliverySendTime, sendTime)
            .set(deliveryTimeZone, zone.id)
            .onConflict(deliveryRunId, stepId)
            .doNothing()
            .execute()
    }

    /** Claims due entries before calling the external mail provider, so retries survive process restarts. */
    @Transactional
    fun claimDue(now: Instant, leaseUntil: Instant, limit: Int): List<PendingEmailWorkflowDelivery> {
        val claimed = dsl
            .select(
                deliveryId,
                userEmail,
                userLogin,
                templateKey,
                firstName,
                lastName,
                productTitle,
                attempts,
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
            .where(
                sentAt.isNull
                    .and(cancelledAt.isNull)
                    .and(runCancelledAt.isNull)
                    .and(nextAttemptAt.le(now))
            ).orderBy(nextAttemptAt.asc())
            .limit(limit)
            // Reason: PostgreSQL cannot lock rows of the nullable side of outer joins; lock only claimed deliveries.
            .forUpdate()
            .of(deliveries)
            .skipLocked()
            .fetch()

        claimed.forEach { record ->
            dsl
                .update(deliveries)
                .set(attempts, record[attempts]!! + 1)
                .set(nextAttemptAt, leaseUntil)
                .where(deliveryId.eq(record[deliveryId]!!).and(sentAt.isNull).and(cancelledAt.isNull))
                .execute()
        }
        return claimed.map { record ->
            PendingEmailWorkflowDelivery(
                id = record[deliveryId]!!,
                recipientEmail = record[userEmail],
                recipientLogin = record[userLogin],
                templateKey = record[templateKey]!!,
                firstName = record[firstName].orEmpty(),
                lastName = record[lastName].orEmpty(),
                productTitle = record[productTitle].orEmpty(),
                attempts = record[attempts]!! + 1,
                unsubscribeToken = record[runUnsubscribeToken]!!,
                sendTime = record[deliverySendTime],
                timeZone = record[deliveryTimeZone]?.let(ZoneId::of),
                consentBasis = EmailWorkflowConsentBasis.valueOf(record[runConsentBasis]!!)
            )
        }
    }

    fun markSent(deliveryId: String, at: Instant) {
        dsl
            .update(deliveries)
            .set(sentAt, at)
            .set(nextAttemptAt, null as Instant?)
            .set(lastError, null as String?)
            .where(
                this.deliveryId
                    .eq(deliveryId)
                    .and(sentAt.isNull)
                    .and(cancelledAt.isNull)
            ).execute()
    }

    fun markFailed(deliveryId: String, retryAt: Instant, error: String) {
        dsl
            .update(deliveries)
            .set(nextAttemptAt, retryAt)
            .set(lastError, error.take(1000))
            .where(
                this.deliveryId
                    .eq(deliveryId)
                    .and(sentAt.isNull)
                    .and(cancelledAt.isNull)
            ).execute()
    }

    fun cancel(deliveryId: String, at: Instant, reason: String) {
        dsl
            .update(deliveries)
            .set(cancelledAt, at)
            .set(nextAttemptAt, null as Instant?)
            .set(lastError, reason.take(1000))
            .where(
                this.deliveryId
                    .eq(deliveryId)
                    .and(sentAt.isNull)
                    .and(cancelledAt.isNull)
            ).execute()
    }

    /** Moves a claimed delivery to a later time without counting the claim as a send attempt. */
    fun reschedule(deliveryId: String, at: Instant) {
        dsl
            .update(deliveries)
            .set(nextAttemptAt, at)
            .set(attempts, attempts.minus(1))
            .where(
                this.deliveryId
                    .eq(deliveryId)
                    .and(sentAt.isNull)
                    .and(cancelledAt.isNull)
            ).execute()
    }

    /** Cancels all deliveries of the run that were not sent yet. */
    fun cancelPendingOfRun(runId: String, at: Instant, reason: String): Int = dsl
        .update(deliveries)
        .set(cancelledAt, at)
        .set(nextAttemptAt, null as Instant?)
        .set(lastError, reason.take(1000))
        .where(deliveryRunId.eq(runId).and(sentAt.isNull).and(cancelledAt.isNull))
        .execute()
}
