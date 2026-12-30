package org.xbery.artbeams.mcp.server

import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.common.context.OperationCtx
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.overview.ResultPage
import org.xbery.artbeams.mcp.access.domain.McpScope
import org.xbery.artbeams.mcp.oauth.AgentPrincipal
import org.xbery.artbeams.users.domain.User

/** Call of a tool by an agent in the name of [user]. */
class ToolCall(
    val agent: AgentPrincipal,
    val ctx: OperationCtx,
    val arguments: ToolArguments
) {
    val user: User get() = agent.user

    val pagination: Pagination get() = Pagination(arguments.int("offset", 0), arguments.int("limit", ToolInput.DEFAULT_LIMIT))
}

/** Changed object for the audit record. */
data class ChangedObject(
    val action: ActionType,
    val type: EntityType,
    val id: String
)

/** Result of a tool that changes something. [data] is sent to the agent. */
class ChangeResult(
    /** Null when nothing is changed yet, for example the agent still has to send a file. */
    val changed: ChangedObject?,
    val data: Map<String, Any?>
)

/**
 * Tool of the MCP server.
 * @author Radek Beran
 */
sealed class McpTool(
    val name: String,
    val title: String,
    val description: String,
    val scope: McpScope,
    /** Operation of the web administration whose permission is needed. */
    val adminRequest: AdminRequest,
    val input: ToolInput
)

/** Tool that only reads. */
class ReadTool(
    name: String,
    title: String,
    description: String,
    scope: McpScope,
    adminRequest: AdminRequest,
    input: ToolInput,
    val read: (ToolCall) -> Any
) : McpTool(name, title, description, scope, adminRequest, input)

/** Tool that changes data. Each use is recorded for audit. */
class ChangeTool(
    name: String,
    title: String,
    description: String,
    scope: McpScope,
    adminRequest: AdminRequest,
    input: ToolInput,
    val change: (ToolCall) -> ChangeResult
) : McpTool(name, title, description, scope, adminRequest, input)

/** Tools for one part of the administration. */
interface McpToolGroup {
    val tools: List<McpTool>
}

/** Page of records for the agent. */
fun <T> ResultPage<T>.toResult(convert: (T) -> Any): Map<String, Any?> = mapOf(
    "total" to pagination.totalCount,
    "offset" to pagination.offset,
    "records" to records.map(convert)
)
