package org.xbery.artbeams.emailworkflows.repository

import org.jooq.DSLContext
import org.jooq.impl.DSL.field
import org.jooq.impl.DSL.name
import org.jooq.impl.DSL.table
import org.jooq.impl.SQLDataType
import org.springframework.stereotype.Repository
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.persistence.jooq.instantField
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflow
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowStep
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowTrigger
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

@Repository
class EmailWorkflowRepository(
    private val dsl: DSLContext
) {
    private val workflows = table(name("email_workflows"))
    private val steps = table(name("email_workflow_steps"))
    private val workflowId = field(name("id"), String::class.java)
    private val created = instantField(name("created"))
    private val createdBy = field(name("created_by"), String::class.java)
    private val modified = instantField(name("modified"))
    private val modifiedBy = field(name("modified_by"), String::class.java)
    private val productId = field(name("product_id"), String::class.java)
    private val workflowName = field(name("name"), String::class.java)
    private val active = field(name("active"), Boolean::class.java)
    private val triggerEvent = field(name("trigger_event"), String::class.java)
    private val timeZone = field(name("time_zone"), String::class.java)

    // Reason: Explicit typed fields (not selectFrom) so that timestamp columns are converted to Instant.
    private val workflowFields = listOf(workflowId, created, createdBy, modified, modifiedBy, productId, workflowName, active, triggerEvent, timeZone)
    private val stepId = field(name("email_workflow_steps", "id"), String::class.java)
    private val stepWorkflowId = field(name("email_workflow_steps", "workflow_id"), String::class.java)
    private val templateId = field(name("email_template_id"), String::class.java)
    private val stepOrder = field(name("step_order"), Int::class.java)
    private val delayMinutes = field(name("delay_minutes"), Int::class.java)
    private val delayDays = field(name("delay_days"), Int::class.java)
    private val sendTime = field(name("send_time"), SQLDataType.LOCALTIME)
    private val runs = table(name("email_workflow_runs"))
    private val runWorkflowId = field(name("workflow_id"), String::class.java)
    private val deliveries = table(name("email_workflow_deliveries"))
    private val deliveryTemplateId = field(name("template_id"), String::class.java)

    fun findActiveWorkflowsForProduct(id: String, trigger: EmailWorkflowTrigger): List<EmailWorkflow> = dsl
        .select(workflowFields)
        .from(workflows)
        .where(productId.eq(id).and(active.isTrue).and(triggerEvent.eq(trigger.name)))
        .fetch(::toEntity)

    fun hasActiveWorkflow(id: String, trigger: EmailWorkflowTrigger): Boolean =
        dsl.fetchExists(dsl.selectOne().from(workflows).where(productId.eq(id).and(active.isTrue).and(triggerEvent.eq(trigger.name))))

    fun findSteps(workflow: String): List<EmailWorkflowStep> = dsl
        // Reason: explicit typed fields so that send_time is read as LocalTime.
        .select(stepId, templateId, stepOrder, delayMinutes, delayDays, sendTime)
        .from(steps)
        .where(stepWorkflowId.eq(workflow))
        .orderBy(stepOrder.asc())
        .fetch {
            EmailWorkflowStep(it[stepId]!!, it[templateId]!!, it[stepOrder]!!, it[delayMinutes]!!, it[delayDays]!!, it[sendTime])
        }

    fun findAll(): List<EmailWorkflow> = dsl
        .select(workflowFields)
        .from(workflows)
        .orderBy(workflowName.asc())
        .fetch(::toEntity)

    fun findById(idValue: String): EmailWorkflow? = dsl
        .select(workflowFields)
        .from(workflows)
        .where(workflowId.eq(idValue))
        .fetchOne(::toEntity)

    fun save(workflow: EmailWorkflow): EmailWorkflow {
        dsl
            .insertInto(workflows)
            .set(workflowId, workflow.id)
            .set(created, workflow.common.created)
            .set(createdBy, workflow.common.createdBy)
            .set(modified, workflow.common.modified)
            .set(modifiedBy, workflow.common.modifiedBy)
            .set(productId, workflow.productId)
            .set(workflowName, workflow.name)
            .set(active, workflow.active)
            .set(triggerEvent, workflow.trigger.name)
            .set(timeZone, workflow.timeZone.id)
            .execute()
        replaceSteps(workflow.id, workflow.steps)
        return requireNotNull(findById(workflow.id))
    }

    fun update(workflow: EmailWorkflow): EmailWorkflow {
        dsl
            .update(workflows)
            .set(modified, workflow.common.modified)
            .set(modifiedBy, workflow.common.modifiedBy)
            .set(productId, workflow.productId)
            .set(workflowName, workflow.name)
            .set(active, workflow.active)
            .set(triggerEvent, workflow.trigger.name)
            .set(timeZone, workflow.timeZone.id)
            .where(workflowId.eq(workflow.id))
            .execute()
        // Reason: deliveries retain template_id, so replacing steps changes only future acquisitions.
        dsl.deleteFrom(steps).where(stepWorkflowId.eq(workflow.id)).execute()
        replaceSteps(workflow.id, workflow.steps)
        return requireNotNull(findById(workflow.id))
    }

    fun hasRuns(idValue: String): Boolean = dsl.fetchExists(dsl.selectOne().from(runs).where(runWorkflowId.eq(idValue)))

    fun delete(idValue: String): Boolean = dsl.deleteFrom(workflows).where(workflowId.eq(idValue)).execute() == 1

    fun isTemplateReferenced(templateIdValue: String): Boolean =
        dsl.fetchExists(dsl.selectOne().from(steps).where(templateId.eq(templateIdValue))) ||
            dsl.fetchExists(dsl.selectOne().from(deliveries).where(deliveryTemplateId.eq(templateIdValue)))

    private fun replaceSteps(idValue: String, workflowSteps: List<EmailWorkflowStep>) {
        workflowSteps.forEach { step ->
            dsl
                .insertInto(steps)
                .set(stepId, if (step.id.isBlank()) UUID.randomUUID().toString() else step.id)
                .set(stepWorkflowId, idValue)
                .set(templateId, step.emailTemplateId)
                .set(stepOrder, step.order)
                .set(delayMinutes, step.delayMinutes)
                .set(delayDays, step.delayDays)
                .set(sendTime, step.sendTime)
                .execute()
        }
    }

    private fun toEntity(record: org.jooq.Record): EmailWorkflow = EmailWorkflow(
        common = AssetAttributes(record[workflowId]!!, record[created]!!, record[createdBy]!!, record[modified]!!, record[modifiedBy]!!),
        productId = record[productId]!!,
        name = record[workflowName]!!,
        active = record[active]!!,
        steps = findSteps(record[workflowId]!!),
        trigger = EmailWorkflowTrigger.valueOf(record[triggerEvent]!!),
        timeZone = ZoneId.of(record[timeZone]!!)
    )
}
