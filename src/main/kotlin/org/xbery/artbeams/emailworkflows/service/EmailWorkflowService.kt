package org.xbery.artbeams.emailworkflows.service

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.emailtemplates.repository.EmailTemplateRepository
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflow
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowInput
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowStep
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowStepInput
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowTrigger
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowRepository
import org.xbery.artbeams.products.service.ProductService
import java.time.DateTimeException
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

@Service
class EmailWorkflowService(
    private val workflows: EmailWorkflowRepository,
    private val templates: EmailTemplateRepository,
    private val products: ProductService
) {
    fun findAll(): List<EmailWorkflow> = workflows.findAll()

    @Transactional
    fun create(input: EmailWorkflowInput, actorId: String): EmailWorkflow {
        val workflow = toWorkflow(AssetAttributes.EMPTY.updatedWith(actorId), input)
        validateReferences(workflow)
        return workflows.save(workflow)
    }

    @Transactional
    fun update(id: String, input: EmailWorkflowInput, actorId: String): EmailWorkflow {
        val existing = requireNotNull(workflows.findById(id)) { "E-mail workflow not found" }
        val workflow = toWorkflow(existing.common.updatedWith(actorId), input)
        validateReferences(workflow)
        return workflows.update(workflow)
    }

    @Transactional
    fun delete(id: String) {
        requireNotNull(workflows.findById(id)) { "E-mail workflow not found" }
        require(!workflows.hasRuns(id)) { "A workflow with started deliveries cannot be deleted; deactivate it instead" }
        workflows.delete(id)
    }

    private fun toWorkflow(common: AssetAttributes, input: EmailWorkflowInput): EmailWorkflow = EmailWorkflow(
        common = common,
        productId = input.productId,
        name = normalizedName(input.name),
        active = input.active,
        steps = validatedSteps(input.steps),
        trigger = parseTrigger(input.trigger),
        timeZone = parseTimeZone(input.timeZone)
    )

    private fun normalizedName(name: String): String = name.trim().also {
        require(it.isNotBlank() && it.length <= 160) { "Workflow name is required and must be at most 160 characters" }
    }

    private fun parseTrigger(trigger: String): EmailWorkflowTrigger =
        requireNotNull(EmailWorkflowTrigger.entries.find { it.name == trigger }) { "Unknown workflow trigger" }

    private fun parseTimeZone(timeZone: String): ZoneId = try {
        ZoneId.of(timeZone.trim())
    } catch (_: DateTimeException) {
        throw IllegalArgumentException("Time zone must be a valid region ID, e.g. Europe/Prague")
    }

    private fun validatedSteps(steps: List<EmailWorkflowStepInput>): List<EmailWorkflowStep> {
        require(steps.isNotEmpty()) { "At least one complete workflow step is required" }
        return steps.mapIndexed { order, step ->
            require(step.templateId.isNotBlank()) { "Each step needs an e-mail template" }
            require(step.delayDays in 0..EmailWorkflowStep.MAX_DELAY_DAYS) {
                "Days after the trigger must be between 0 and ${EmailWorkflowStep.MAX_DELAY_DAYS}"
            }
            require(step.delayMinutes in 0..MAX_DELAY_MINUTES) { "Delay must be between 0 and $MAX_DELAY_MINUTES minutes" }
            val sendTime = parseSendTime(step.sendTime)
            require(sendTime == null || step.delayMinutes == 0) { "Delay in minutes can be used only without a fixed send time" }
            EmailWorkflowStep("", step.templateId, order, step.delayMinutes, step.delayDays, sendTime)
        }
    }

    private fun parseSendTime(value: String): LocalTime? = value.trim().takeIf { it.isNotEmpty() }?.let {
        try {
            // Reason: browsers submit <input type="time"> as HH:mm, seconds are not needed.
            LocalTime.parse(it).withSecond(0).withNano(0)
        } catch (_: DateTimeParseException) {
            throw IllegalArgumentException("Send time must be in HH:mm format")
        }
    }

    private fun validateReferences(workflow: EmailWorkflow) {
        require(products.findProducts().any { it.id == workflow.productId }) { "Selected product does not exist" }
        workflow.steps.forEach { step ->
            val template = requireNotNull(templates.findById(step.emailTemplateId)) { "Selected e-mail template does not exist" }
            require(!template.systemTemplate) { "System e-mail templates cannot be used in workflows" }
        }
    }

    companion object {
        const val MAX_DELAY_MINUTES = 525_600
    }
}
