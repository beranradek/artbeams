package org.xbery.artbeams.mcp.server

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.xbery.artbeams.activitylog.service.UserActivityLogService
import org.xbery.artbeams.common.tasks.service.BackgroundTaskErrors
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.oauth.AgentPrincipal

/**
 * Records changes done by agents to the log of the system and to the activity log, with the mark `impersonator=agent`.
 * Texts and personal data are not recorded.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class McpAudit(
    private val activityLogService: UserActivityLogService
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    /** Records a saved change. @return false when only the log of the system has the record */
    fun changed(agent: AgentPrincipal, tool: McpTool, changed: ChangedObject): Boolean {
        logger.info(
            "Change by an agent: impersonator=$IMPERSONATOR user=${agent.user.id} tool=${tool.name} action=${changed.action.value} " +
                "object=${changed.type.value}:${changed.id} client=\"${agent.clientName}\""
        )
        return try {
            activityLogService.logActivity(
                userId = agent.user.id,
                actionType = changed.action,
                entityType = changed.type,
                entityId = changed.id,
                details = "tool=${tool.name} client=${agent.clientName}",
                impersonator = IMPERSONATOR
            )
            true
        } catch (e: Exception) {
            logger.error("Record of the change by an agent was not saved to the activity log: ${BackgroundTaskErrors.describe(e)}")
            false
        }
    }

    /** Records a call that was refused or failed. */
    fun failed(agent: AgentPrincipal, tool: McpTool, reason: String) {
        logger.warn("Tool of an agent failed: impersonator=$IMPERSONATOR user=${agent.user.id} tool=${tool.name} reason=$reason")
    }

    companion object {
        const val IMPERSONATOR = "agent"
    }
}
