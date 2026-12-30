package org.xbery.artbeams.mcp.tools

import org.springframework.stereotype.Component
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.emailtemplates.domain.EmailTemplate
import org.xbery.artbeams.emailtemplates.service.EmailTemplateService
import org.xbery.artbeams.mcp.access.domain.McpScope
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.server.ActiveContentGuard
import org.xbery.artbeams.mcp.server.AdminRequests
import org.xbery.artbeams.mcp.server.ChangeResult
import org.xbery.artbeams.mcp.server.ChangeTool
import org.xbery.artbeams.mcp.server.ChangedObject
import org.xbery.artbeams.mcp.server.McpTool
import org.xbery.artbeams.mcp.server.McpToolGroup
import org.xbery.artbeams.mcp.server.ReadTool
import org.xbery.artbeams.mcp.server.ToolInput
import org.xbery.artbeams.mcp.server.ToolInputException

/**
 * Templates of e-mails.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class EmailTemplateTools(
    private val emailTemplateService: EmailTemplateService,
    private val activeContentGuard: ActiveContentGuard
) : McpToolGroup {
    override val tools: List<McpTool> = listOf(
        ReadTool(
            "email_template_list",
            "List e-mail templates",
            "Lists templates of e-mails with subjects and HTML bodies. System templates are used by the application itself.",
            McpScope.EMAILS_READ,
            AdminRequests.EMAIL_TEMPLATES,
            ToolInput { string("key", "Returns only the template with this key.", MAX_KEY_LENGTH) }
        ) { call ->
            val key = call.arguments.string("key")
            mapOf("records" to emailTemplateService.findAll().filter { key == null || it.templateKey == key }.map(::toDetail))
        },
        ChangeTool(
            "email_template_create",
            "Create an e-mail template",
            "Creates a template. No e-mail is sent until a workflow uses it.",
            McpScope.EMAILS_WRITE,
            AdminRequests.EMAIL_TEMPLATE_ADD,
            ToolInput {
                string("key", "Unique key of the template, it cannot be changed later.", MAX_KEY_LENGTH, required = true, pattern = "^[a-z0-9-]+$")
                content(isNew = true)
            }
        ) { call ->
            val body = call.arguments.requireString("body_html")
            requireNoSecretLink(call.arguments.requireString("subject"), body)
            activeContentGuard.requireSafeSubject(call.arguments.requireString("subject"))
            activeContentGuard.requireSafeEmail("", body)
            val key = call.arguments.requireString("key")
            toResult(ActionType.CONTENT_CREATED, emailTemplateService.create(key, call.arguments.requireString("subject"), body, call.user.id))
        },
        ChangeTool(
            "email_template_update",
            "Change an e-mail template",
            "Changes the subject or the body. The next e-mails to customers use the change at once and there is no history. " +
                "Placeholders in the text must stay. Templates with a login or confirmation link cannot be changed by agents.",
            McpScope.EMAILS_WRITE,
            AdminRequests.EMAIL_TEMPLATE_UPDATE,
            ToolInput {
                id("id", "Id of the template from email_template_list.")
                content(isNew = false)
            }
        ) { call ->
            val current = emailTemplateService.requireById(call.arguments.requireString("id"))
            val body = call.arguments.string("body_html", current.bodyHtml)
            val subject = call.arguments.string("subject", current.subject)
            requireNoSecretLink(current.subject, current.bodyHtml, subject, body)
            activeContentGuard.requireSafeSubject(subject)
            activeContentGuard.requireSafeEmail(current.bodyHtml, body)
            toResult(ActionType.CONTENT_UPDATED, emailTemplateService.update(current.id, subject, body, call.user.id))
        }
    )

    private fun ToolInput.content(isNew: Boolean) {
        string("subject", "Subject.", EmailTemplateService.MAX_SUBJECT_LENGTH, required = isNew)
        string("body_html", "Whole HTML of the e-mail.", MAX_BODY_LENGTH, required = isNew)
    }

    // Reason: who gets the link from such an e-mail gets the account, and a changed address of the login page can steal a password.
    // So a text prepared by an agent must not be around these links or instead of them.
    private fun requireNoSecretLink(vararg texts: String) {
        if (texts.any(SECRET_LINK::containsMatchIn)) {
            throw ToolInputException(
                "Agents cannot save an e-mail template with a login or confirmation link. A user can do it in the administration."
            )
        }
    }

    private fun toResult(action: ActionType, saved: EmailTemplate) =
        ChangeResult(ChangedObject(action, EntityType.EMAIL_TEMPLATE, saved.id), toDetail(saved))

    private fun toDetail(template: EmailTemplate): Map<String, Any?> = mapOf(
        "id" to template.id,
        "key" to template.templateKey,
        "subject" to template.subject,
        "body_html" to template.bodyHtml,
        "system_template" to template.systemTemplate
    )

    private companion object {
        const val MAX_KEY_LENGTH = 80
        val SECRET_LINK = Regex("\\{\\{[#/]?(tokenUrl|confirmationUrl|memberLoginUrl|forgottenPasswordUrl)}}")
        const val MAX_BODY_LENGTH = 200_000
    }
}
