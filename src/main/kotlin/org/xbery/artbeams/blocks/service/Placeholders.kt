package org.xbery.artbeams.blocks.service

import org.springframework.web.util.HtmlUtils

/** Marks like `{{price}}` that are replaced by data in the final HTML. */
object Placeholders {
    // Reason: spaces are trimmed by the code, a pattern with \s* is very slow for a text with many spaces.
    private val PLACEHOLDER = Regex("\\{\\{([^{}]*)}}")

    fun findNames(text: String): List<String> = PLACEHOLDER.findAll(text).map { it.name() }.toList()

    /** Replaces known placeholders. The values are escaped, so they cannot add HTML. Unknown placeholders stay in the text. */
    fun replace(html: String, values: Map<String, String>): String =
        replaceInText(html, values.mapValues { HtmlUtils.htmlEscape(it.value, Charsets.UTF_8.name()) })

    /** The same for a plain text that a template escapes later. */
    fun replaceInText(text: String, values: Map<String, String>): String = PLACEHOLDER.replace(text) { values[it.name()] ?: it.value }

    private fun MatchResult.name(): String = groupValues[1].trim()
}
