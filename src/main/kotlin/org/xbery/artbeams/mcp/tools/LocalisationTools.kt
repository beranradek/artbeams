package org.xbery.artbeams.mcp.tools

import org.springframework.stereotype.Component
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.localisation.domain.EditedLocalisation
import org.xbery.artbeams.localisation.domain.Localisation
import org.xbery.artbeams.localisation.service.LocalisationService
import org.xbery.artbeams.mcp.access.domain.McpScope
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.server.AdminRequests
import org.xbery.artbeams.mcp.server.ChangeResult
import org.xbery.artbeams.mcp.server.ChangeTool
import org.xbery.artbeams.mcp.server.ChangedObject
import org.xbery.artbeams.mcp.server.McpTool
import org.xbery.artbeams.mcp.server.McpToolGroup
import org.xbery.artbeams.mcp.server.ReadTool
import org.xbery.artbeams.mcp.server.ToolCall
import org.xbery.artbeams.mcp.server.ToolInput
import org.xbery.artbeams.mcp.server.ToolInputException
import org.xbery.artbeams.mcp.server.WebsiteTextGuard
import org.xbery.artbeams.mcp.server.toResult

/**
 * Texts of the website.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class LocalisationTools(
    private val localisationService: LocalisationService,
    private val websiteTextGuard: WebsiteTextGuard
) : McpToolGroup {
    override val tools: List<McpTool> = listOf(
        ReadTool(
            "localisation_list",
            "List texts of the website",
            "Lists texts of the website (localisations) with their keys, sorted by the key.",
            McpScope.LOCALISATIONS_READ,
            AdminRequests.LOCALISATIONS,
            ToolInput {
                string("search", "Part of a key or a value.", MAX_KEY_LENGTH)
                page()
            }
        ) { call -> localisationService.findLocalisations(call.pagination, call.arguments.string("search")).toResult(::toDetail) },
        ChangeTool(
            "localisation_create",
            "Add a text of the website",
            "Adds a text under a new key. It is public at once where the key is used.",
            McpScope.LOCALISATIONS_WRITE,
            AdminRequests.LOCALISATION_SAVE,
            ToolInput { entry() }
        ) { call ->
            val key = call.arguments.requireString("key")
            if (localisationService.findByKey(key) != null) throw ToolInputException("The key $key already exists, use localisation_update")
            save(originalKey = "", currentValue = "", call, ActionType.CONTENT_CREATED)
        },
        ChangeTool(
            "localisation_update",
            "Change a text of the website",
            "Replaces the value of an existing key. It is public at once and there is no history: show the user the old value from localisation_list.",
            McpScope.LOCALISATIONS_WRITE,
            AdminRequests.LOCALISATION_SAVE,
            ToolInput { entry() }
        ) { call ->
            val key = call.arguments.requireString("key")
            val current = localisationService.findByKey(key) ?: throw ToolInputException("The key $key does not exist, use localisation_create")
            save(originalKey = key, currentValue = current.entryValue, call, ActionType.CONTENT_UPDATED)
        }
    )

    private fun ToolInput.entry() {
        string("key", "Key of the text, for example website.title.", MAX_KEY_LENGTH, required = true, pattern = KEY_PATTERN)
        string("value", "Text. Placeholders such as {0} must stay.", MAX_VALUE_LENGTH, required = true)
    }

    private fun save(originalKey: String, currentValue: String, call: ToolCall, action: ActionType): ChangeResult {
        val value = call.arguments.requireString("value")
        websiteTextGuard.requireSafe(call.arguments.requireString("key"), currentValue, value)
        val saved = localisationService.saveLocalisation(EditedLocalisation(originalKey, call.arguments.requireString("key"), value))
        return ChangeResult(ChangedObject(action, EntityType.LOCALISATION, saved.entryKey), toDetail(saved) + ("previous_value" to currentValue))
    }

    private fun toDetail(localisation: Localisation): Map<String, Any?> = mapOf("key" to localisation.entryKey, "value" to localisation.entryValue)

    private companion object {
        const val MAX_KEY_LENGTH = 120
        const val MAX_VALUE_LENGTH = 1000
        const val KEY_PATTERN = "^[A-Za-z0-9._-]+$"
    }
}
