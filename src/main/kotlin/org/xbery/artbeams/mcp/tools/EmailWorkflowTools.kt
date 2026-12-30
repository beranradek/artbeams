package org.xbery.artbeams.mcp.tools

import org.springframework.stereotype.Component
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflow
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowInput
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowStep
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowStepInput
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowTrigger
import org.xbery.artbeams.emailworkflows.service.EmailWorkflowService
import org.xbery.artbeams.mcp.access.domain.McpScope
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.server.AdminRequests
import org.xbery.artbeams.mcp.server.ChangeResult
import org.xbery.artbeams.mcp.server.ChangeTool
import org.xbery.artbeams.mcp.server.ChangedObject
import org.xbery.artbeams.mcp.server.McpTool
import org.xbery.artbeams.mcp.server.McpToolGroup
import org.xbery.artbeams.mcp.server.ReadTool
import org.xbery.artbeams.mcp.server.ToolArguments
import org.xbery.artbeams.mcp.server.ToolInput
import org.xbery.artbeams.mcp.server.ToolInputException

/**
 * Series of e-mails for customers of a product.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class EmailWorkflowTools(
    private val emailWorkflowService: EmailWorkflowService
) : McpToolGroup {
    private val step = ToolInput {
        id("template_id", "Id of an e-mail template that is not a system one.")
        integer("delay_days", "Days after the trigger. Default 0.", 0, EmailWorkflowStep.MAX_DELAY_DAYS)
        string(
            "send_time",
            "Local time HH:mm on that day. Empty: the exact delay.",
            MAX_TIME_LENGTH,
            nullable = true,
            pattern = "^([0-9]{2}:[0-9]{2})?$"
        )
        integer("delay_minutes", "Minutes added to days, only without send_time. Default 0.", 0, EmailWorkflowService.MAX_DELAY_MINUTES)
    }

    override val tools: List<McpTool> = listOf(
        ReadTool(
            "email_workflow_list",
            "List e-mail workflows",
            "Lists series of e-mails that are sent to customers after an event with a product.",
            McpScope.EMAILS_READ,
            AdminRequests.EMAIL_WORKFLOWS,
            ToolInput {}
        ) { mapOf("records" to emailWorkflowService.findAll().map(::toDetail)) },
        ChangeTool(
            "email_workflow_create",
            "Create an e-mail workflow",
            "Creates a series of e-mails. It is not active unless active is true. An active one sends real e-mails to customers.",
            McpScope.EMAILS_WRITE,
            AdminRequests.EMAIL_WORKFLOW_ADD,
            ToolInput { attributes(isNew = true) }
        ) { call ->
            toResult(ActionType.CONTENT_CREATED, emailWorkflowService.create(toInput(call.arguments, null), call.user.id))
        },
        ChangeTool(
            "email_workflow_update",
            "Change an e-mail workflow",
            "Changes the given attributes, others stay, steps replace all steps. A change of an active workflow is valid at once. There is no history.",
            McpScope.EMAILS_WRITE,
            AdminRequests.EMAIL_WORKFLOW_UPDATE,
            ToolInput {
                id("id", "Id of the workflow.")
                attributes(isNew = false)
            }
        ) { call ->
            val current = emailWorkflowService.findAll().find { it.id == call.arguments.requireString("id") }
                ?: throw ToolInputException("E-mail workflow not found")
            toResult(ActionType.CONTENT_UPDATED, emailWorkflowService.update(current.id, toInput(call.arguments, current), call.user.id))
        }
    )

    private fun ToolInput.attributes(isNew: Boolean) {
        string("product_id", "Id of the product.", ToolInput.MAX_ID_LENGTH, required = isNew)
        string("name", "Name for the administration.", MAX_NAME_LENGTH, required = isNew)
        boolean("active", "Whether the workflow starts for new events. Default false.")
        string(
            "trigger",
            "ACQUISITION: the customer got the product (default). DOWNLOAD: the customer downloaded it.",
            MAX_NAME_LENGTH,
            values = EmailWorkflowTrigger.entries.map { it.name }
        )
        string("time_zone", "Time zone of send_time. Default Europe/Prague.", MAX_NAME_LENGTH)
        objects("steps", "All e-mails of the series in their order.", required = isNew, step, MAX_STEPS)
    }

    private fun toInput(arguments: ToolArguments, current: EmailWorkflow?) = EmailWorkflowInput(
        productId = arguments.string("product_id", current?.productId.orEmpty()),
        name = arguments.string("name", current?.name.orEmpty()),
        active = arguments.boolean("active", current?.active ?: false),
        trigger = arguments.string("trigger", (current?.trigger ?: EmailWorkflowTrigger.ACQUISITION).name),
        timeZone = arguments.string("time_zone", (current?.timeZone ?: EmailWorkflow.DEFAULT_TIME_ZONE).id),
        steps = arguments.objects("steps")?.map(::toStep) ?: current
            ?.steps
            .orEmpty()
            .sortedBy { it.order }
            .map(::toStep)
    )

    private fun toStep(arguments: ToolArguments) = EmailWorkflowStepInput(
        arguments.requireString("template_id"),
        arguments.int("delay_days", 0),
        arguments.string("send_time").orEmpty(),
        arguments.int("delay_minutes", 0)
    )

    private fun toStep(step: EmailWorkflowStep) =
        EmailWorkflowStepInput(step.emailTemplateId, step.delayDays, step.sendTime?.toString().orEmpty(), step.delayMinutes)

    private fun toResult(action: ActionType, saved: EmailWorkflow) =
        ChangeResult(ChangedObject(action, EntityType.EMAIL_WORKFLOW, saved.id), toDetail(saved))

    private fun toDetail(workflow: EmailWorkflow): Map<String, Any?> = mapOf(
        "id" to workflow.id,
        "product_id" to workflow.productId,
        "name" to workflow.name,
        "active" to workflow.active,
        "trigger" to workflow.trigger.name,
        "time_zone" to workflow.timeZone.id,
        "steps" to workflow.steps.sortedBy { it.order }.map {
            mapOf(
                "template_id" to it.emailTemplateId,
                "delay_days" to it.delayDays,
                "send_time" to it.sendTime?.toString(),
                "delay_minutes" to it.delayMinutes
            )
        }
    )

    private companion object {
        const val MAX_NAME_LENGTH = 160
        const val MAX_TIME_LENGTH = 5
        const val MAX_STEPS = 30
    }
}
