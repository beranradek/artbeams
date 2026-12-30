package org.xbery.artbeams.emailtemplates.service

import org.springframework.web.util.HtmlUtils

/**
 * Renders only named {{placeholders}}. Values are escaped before entering HTML.
 * A part between {{#name}} and {{/name}} is left out when the value is blank.
 */
object EmailTemplateRenderer {
    private val placeholder = Regex("\\{\\{([A-Za-z][A-Za-z0-9]*)}}")
    private val optionalPart = Regex("\\{\\{#([A-Za-z][A-Za-z0-9]*)}}(.*?)\\{\\{/\\1}}", RegexOption.DOT_MATCHES_ALL)
    private val partMark = Regex("\\{\\{[#/][^}]*}}")

    fun renderSubject(source: String, variables: Map<String, String>): String = render(source, variables, false)

    fun renderHtml(source: String, variables: Map<String, String>): String = render(source, variables, true)

    private fun render(source: String, variables: Map<String, String>, html: Boolean): String =
        placeholder.replace(selectParts(source, variables).also(::requireNoPartMark)) { match ->
            val value = valueOf(match.groupValues[1], variables)
            if (html) HtmlUtils.htmlEscape(value) else value
        }

    // Reason: parts are selected in the source before values are filled in, so a value can never be taken as a part.
    private fun selectParts(source: String, variables: Map<String, String>): String = optionalPart.replace(source) { match ->
        val (key, content) = match.destructured
        if (valueOf(key, variables).isBlank()) "" else selectParts(content, variables)
    }

    private fun requireNoPartMark(source: String) {
        val mark = partMark.find(source)?.value
        require(mark == null) { "Part of the e-mail template has no pair: $mark" }
    }

    private fun valueOf(key: String, variables: Map<String, String>): String =
        requireNotNull(variables[key]) { "Missing e-mail template variable {{$key}}" }
}
