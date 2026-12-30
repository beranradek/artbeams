package org.xbery.artbeams.mcp.server

import org.springframework.stereotype.Component
import org.xbery.artbeams.mcp.config.ConditionalOnMcp

/**
 * Checks texts of the website (localisations) from an agent.
 *
 * Reason: templates write them without escaping to different places: into the content of a page, but also into the title, attributes and
 * addresses. The place is not known here, so a character with a meaning in HTML is allowed only when the current text already has it,
 * and a tag only when it is a simple one or the current text has the same one.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class WebsiteTextGuard(
    private val activeContentGuard: ActiveContentGuard
) {
    /** @param currentText empty for a new key */
    fun requireSafe(key: String, currentText: String, newText: String) {
        if (TECHNICAL_KEYS.any(key::startsWith)) throw ToolInputException("The key $key is a technical setting, agents cannot change it")
        if (newText == currentText) return
        activeContentGuard.requireNoNewActiveContent(currentText, newText)
        if (ActiveContentGuard.isScriptAddress(currentText) || ActiveContentGuard.isScriptAddress(newText)) {
            throw ToolInputException("Agents cannot save an address that runs a script")
        }
        val currentTags = TAG.findAll(currentText).map { it.value }.toSet()
        if (RAW_TEXT_ELEMENT.containsMatchIn(currentText)) {
            throw ToolInputException(
                "The current text has a script or a style. Agents cannot change such a text, a user can do it in the administration."
            )
        }
        val withoutTags = TAG.replace(newText) { if (currentTags.isNotEmpty() && isAllowed(it.value, currentTags)) "" else it.value }
        val added = SPECIAL_CHARACTERS.filter { it in withoutTags && (it == '<' || it !in currentText) }
        if (added.isNotEmpty() || ENTITY.containsMatchIn(withoutTags)) {
            throw ToolInputException(
                "This text can be used in a title, an attribute or an address. Agents can use these characters only when the current text " +
                    "already has them: ${added.toList().joinToString(
                        " "
                    ).ifEmpty { "HTML entities" }}. Use typographic quotes. In a text that already " +
                    "has HTML, only its present tags and ${SIMPLE_TAGS.joinToString(", ")} without attributes are allowed."
            )
        }
    }

    private fun isAllowed(tag: String, currentTags: Set<String>): Boolean = tag in currentTags || SIMPLE_TAG.matches(tag)

    private companion object {
        val TECHNICAL_KEYS = listOf("recaptcha.")
        val RAW_TEXT_ELEMENT = Regex("<(script|style)\\b", RegexOption.IGNORE_CASE)
        val SIMPLE_TAGS = listOf("b", "strong", "i", "em", "u", "small", "br", "p", "span", "ul", "ol", "li")
        val SIMPLE_TAG = Regex("</?(${SIMPLE_TAGS.joinToString("|")}) ?/?>")

        /** One whole tag with attributes in double quotes. Anything else is not taken as a tag. */
        val TAG = Regex("</?[A-Za-z][A-Za-z0-9]*(?:\\s+[A-Za-z][A-Za-z0-9-]*(?:=\"[^\"<>]*\")?)*\\s*/?>")
        const val SPECIAL_CHARACTERS = "<>\"'`\\"

        /** Entities that could become one of the special characters. */
        val ENTITY = Regex("&(#|lt|gt|quot|apos|colon|tab|newline|grave|bsol)", RegexOption.IGNORE_CASE)
    }
}
