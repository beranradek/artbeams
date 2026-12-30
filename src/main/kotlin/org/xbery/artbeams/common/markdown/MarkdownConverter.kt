package org.xbery.artbeams.common.markdown

import com.vladsch.flexmark.ext.attributes.AttributesExtension
import com.vladsch.flexmark.ext.tables.TablesExtension
import com.vladsch.flexmark.html.HtmlRenderer
import com.vladsch.flexmark.parser.Parser
import com.vladsch.flexmark.util.ast.Document
import com.vladsch.flexmark.util.data.MutableDataSet
import org.springframework.stereotype.Service
import org.xbery.artbeams.common.error.InvalidInputException

/**
 * Converts markdown to HTML.
 * @author Radek Beran
 */
@Service
open class MarkdownConverter {
    private lateinit var markdownParser: Parser
    private lateinit var htmlRenderer: HtmlRenderer

    init {
        val options = MutableDataSet()
        options.set(Parser.EXTENSIONS, listOf(AttributesExtension.create(), TablesExtension.create()))
        // uncomment to convert soft-breaks to hard breaks
        //options.set(HtmlRenderer.SOFT_BREAK, "<br />\n")

        markdownParser = Parser.builder(options).build()
        htmlRenderer = HtmlRenderer.builder(options).build()
    }

    /** @throws InvalidInputException when the text is nested too deep, flexmark is recursive and has no limit */
    open fun markdownToHtml(markdown: String): String = try {
        requireLimitedLines(markdown)
        val node: Document = markdownParser.parse(markdown).requireLimitedDepth()
        htmlRenderer.render(node)
    } catch (ex: NestedTooDeepException) {
        throw InvalidInputException(TOO_DEEP_MESSAGE, ex)
    } catch (_: StackOverflowError) {
        // Reason: the parser itself can fail before the depth is known.
        throw InvalidInputException(TOO_DEEP_MESSAGE)
    }

    private companion object {
        const val TOO_DEEP_MESSAGE =
            "The text is nested too deep. Quotes, lists and formatting inside each other can have at most $MAX_DEPTH levels. Make the text simpler."
    }
}
