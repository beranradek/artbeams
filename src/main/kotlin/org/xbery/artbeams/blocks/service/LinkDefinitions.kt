package org.xbery.artbeams.blocks.service

import com.vladsch.flexmark.ast.Reference
import com.vladsch.flexmark.parser.Parser
import org.xbery.artbeams.common.markdown.requireLimitedLines
import org.xbery.artbeams.common.markdown.withFallback

/** Markdown definitions of links and images, `[name]: address "title"`. */
internal object LinkDefinitions {
    private val parser: Parser = Parser.builder().build()

    class Found(
        val definitions: List<String>,
        val isOnlyDefinitions: Boolean
    )

    /** Finds definitions outside of lists and quotes. Markdown itself decides what is a definition. */
    fun find(markdown: String): Found {
        if ("]:" !in markdown) return Found(emptyList(), false)
        val nodes = withFallback({ emptyList() }) {
            requireLimitedLines(markdown)
            parser.parse(markdown).children.toList()
        }
        val definitions = nodes.filterIsInstance<Reference>()
        return Found(definitions.map { it.chars.toString().trim() }, definitions.isNotEmpty() && definitions.size == nodes.size)
    }
}
