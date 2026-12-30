package org.xbery.artbeams.blocks.service

import com.vladsch.flexmark.ast.Code
import com.vladsch.flexmark.ast.Heading
import com.vladsch.flexmark.ast.HtmlBlockBase
import com.vladsch.flexmark.ast.HtmlInlineBase
import com.vladsch.flexmark.ast.Image
import com.vladsch.flexmark.ast.ImageRef
import com.vladsch.flexmark.ast.Paragraph
import com.vladsch.flexmark.ast.SoftLineBreak
import com.vladsch.flexmark.ast.Text
import com.vladsch.flexmark.ast.util.TextCollectingVisitor
import com.vladsch.flexmark.ext.tables.TableCaption
import com.vladsch.flexmark.ext.tables.TableCell
import com.vladsch.flexmark.ext.tables.TablesExtension
import com.vladsch.flexmark.html.AttributeProvider
import com.vladsch.flexmark.html.HtmlRenderer
import com.vladsch.flexmark.html.IndependentAttributeProviderFactory
import com.vladsch.flexmark.html.renderer.LinkResolverContext
import com.vladsch.flexmark.parser.Parser
import com.vladsch.flexmark.util.ast.Document
import com.vladsch.flexmark.util.ast.Node
import com.vladsch.flexmark.util.data.DataKey
import com.vladsch.flexmark.util.data.MutableDataSet
import org.springframework.stereotype.Component
import org.springframework.web.util.HtmlUtils
import org.xbery.artbeams.blocks.domain.BlockProblem
import org.xbery.artbeams.blocks.domain.ImageSources
import org.xbery.artbeams.blocks.domain.LinkTargets
import org.xbery.artbeams.blocks.domain.MarkdownImage
import org.xbery.artbeams.blocks.domain.MarkdownPart
import org.xbery.artbeams.common.markdown.requireLimitedDepth
import org.xbery.artbeams.common.markdown.requireLimitedLines
import org.xbery.artbeams.common.markdown.withFallback
import java.util.IdentityHashMap

/**
 * Converts Markdown of blocks to HTML that is safe also when the author of the text is not trusted.
 *
 * It supports the whole style guide (docs/style_guide.md) with the same syntax and the same HTML as [org.xbery.artbeams.common.markdown.MarkdownConverter].
 * Unlike it, HTML is printed as text, links and images have allowed addresses only, and `{...}` accepts only the classes from [CLASSES].
 *
 * @author Radek Beran
 */
@Component
class StrictMarkdown {
    private val options = MutableDataSet().apply {
        set(Parser.EXTENSIONS, listOf(TablesExtension.create()))
        set(HtmlRenderer.ESCAPE_HTML, true)
        // Reason: identifiers of headings are not printed, and flexmark throws for some texts when it makes them.
        set(HtmlRenderer.GENERATE_HEADER_ID, false)
    }
    private val parser: Parser = Parser.builder(options).build()
    private val renderer: HtmlRenderer = HtmlRenderer.builder(options).attributeProviderFactory(ClassProviderFactory).build()

    /** @param linkDefinitions definitions of links from the whole text */
    fun toHtml(markdown: String, linkDefinitions: String = ""): String =
        withFallback({ "<p>${escape(markdown)}</p>\n" }) { render(markdown, linkDefinitions) }

    /** Converts a text of one line, for example a title of a card. The result has no element of a block around it. */
    fun toInlineHtml(markdown: String, linkDefinitions: String = ""): String = withFallback({ escape(markdown) }) {
        render(asHeading(markdown), linkDefinitions).trim().substringAfter('>').removeSuffix("</h$INLINE_LEVEL>")
    }

    private fun escape(markdown: String): String = HtmlUtils.htmlEscape(markdown, Charsets.UTF_8.name())

    private fun render(markdown: String, linkDefinitions: String): String {
        val document = parse(markdown, linkDefinitions)
        val classes = IdentityHashMap<Node, String>()
        document.descendants.toList().forEach { node ->
            MarkdownNodes.removeForbidden(node, document)
            MarkdownNodes.takeClasses(node).takeIf { it.isNotEmpty() }?.let { classes[node] = it.joinToString(" ") }
        }
        document.set(CLASSES_OF_NODES, classes)
        return renderer.render(document)
    }

    fun findImages(markdown: String, linkDefinitions: String = ""): List<MarkdownImage> = withFallback({ emptyList() }) {
        val document = parse(markdown, linkDefinitions)
        document.descendants.toList().mapNotNull { node ->
            val source = MarkdownNodes.imageSource(node, document)?.takeIf { ImageSources.isAllowed(it) } ?: return@mapNotNull null
            val title = if (node is ImageRef) node.getReferenceNode(document)?.title else (node as Image).title
            MarkdownImage(source, TextCollectingVisitor().collectAndGetText(node), title?.unescape()?.ifBlank { null })
        }
    }

    /** Finds numbers of lines with headings of level 1. */
    fun findMainHeadings(part: MarkdownPart): List<Int> = withFallback({ emptyList() }) {
        val document = parse(part.markdown, "")
        document.descendants.filter { it is Heading && it.level == 1 }.map { part.line + document.getLineNumber(it.startOffset) }
    }

    /** Finds everything that the author probably expects to work, but it is printed as text or left out. */
    fun validate(part: MarkdownPart, linkDefinitions: String = ""): List<BlockProblem> =
        withFallback({ listOf(BlockProblem.error(part.line, "This text is nested too deep or cannot be read. Make it simpler.")) }) {
            val document = parse(part.markdown, linkDefinitions)
            val nodes = document.descendants.toList()
            val lines = LineNumbers(part.markdown, part.line)
            val problems = nodes.mapNotNull { validateNode(it, document, lines.at(it.startOffset)) }
            nodes.forEach { MarkdownNodes.takeClasses(it) }
            (problems + nodes.flatMap { validateAttributes(it, lines.at(it.startOffset)) }).sortedBy { it.line }
        }

    /** The same as [validate] for a text converted by [toInlineHtml]. */
    fun validateInline(part: MarkdownPart, linkDefinitions: String = ""): List<BlockProblem> =
        validate(part.copy(markdown = asHeading(part.markdown)), linkDefinitions) + validateInlineClasses(part, linkDefinitions)

    /** Reason: classes belong to the element around the text, and the text of one line has none. */
    private fun validateInlineClasses(part: MarkdownPart, linkDefinitions: String): List<BlockProblem> = withFallback({ emptyList() }) {
        parse(asHeading(part.markdown), linkDefinitions).descendants.toList().flatMap { MarkdownNodes.takeClasses(it) }.map {
            BlockProblem.error(part.line, "The class {.$it} does not work in a title.")
        }
    }

    /** Returns whether there is any text that is not a description of an image. */
    fun hasTextBesideImages(markdown: String, linkDefinitions: String = ""): Boolean = withFallback({ false }) {
        parse(markdown, linkDefinitions).descendants.any { node ->
            node is Text && node.chars.isNotBlank() && generateSequence(node.parent) { it.parent }.none { it is Image || it is ImageRef }
        }
    }

    private fun validateNode(node: Node, document: Document, line: Int): BlockProblem? {
        val address = MarkdownNodes.linkAddress(node, document)
        val image = MarkdownNodes.imageSource(node, document)
        return when {
            node is HtmlBlockBase || node is HtmlInlineBase -> {
                BlockProblem.error(line, "HTML is not allowed here: ${excerpt(node)}")
            }

            address != null && !LinkTargets.isAllowed(address) -> {
                BlockProblem.error(line, "This link is not allowed: $address. Use ${LinkTargets.DESCRIPTION}.")
            }

            image != null && !ImageSources.isAllowed(image) -> {
                BlockProblem.error(line, "This image is not allowed: $image. Use ${ImageSources.DESCRIPTION}.")
            }

            image != null && TextCollectingVisitor().collectAndGetText(node).isBlank() -> {
                BlockProblem.warning(line, "The image $image has no description for blind visitors.")
            }

            MarkdownNodes.isWithoutDefinition(node, document) -> {
                BlockProblem.warning(line, "The address of ${excerpt(node)} is missing. Add a line [name]: address.")
            }

            MarkdownNodes.hasWrongLanguage(node) -> {
                BlockProblem.warning(line, "The language of the code can have only letters, digits and characters _ + # . -")
            }

            else -> {
                null
            }
        }
    }

    /** Finds `{...}` that stayed in the text of a paragraph, heading or table. */
    private fun validateAttributes(block: Node, blockLine: Int): List<BlockProblem> {
        if (block !is Paragraph && block !is Heading && block !is TableCell && block !is TableCaption) return emptyList()
        val source = block.chars.toString()
        var position = 0
        // Reason: a text can be divided to more nodes, for example by quotation marks, so the whole block is checked and not the nodes.
        return BRACES
            .findAll(plainText(block))
            .filter { isAttribute(it.groupValues[1]) }
            .map { match ->
                val found = source.indexOf(match.value, position)
                if (found >= 0) position = found + match.value.length
                BlockProblem.error(
                    blockLine + source.take(maxOf(found, 0)).count { it == '\n' },
                    "This is not allowed or not in the right place: ${match.value}. " +
                        "Allowed at the end of a paragraph or heading: ${CLASSES.joinToString(", ") { name -> "{.$name}" }}."
                )
            }.toList()
    }

    private fun isAttribute(content: String): Boolean = content.trimStart().let { it.startsWith('.') || it.startsWith('#') } || '=' in content

    private fun parse(markdown: String, linkDefinitions: String): Document {
        requireLimitedLines(markdown)
        return parser.parse(if (linkDefinitions.isBlank()) markdown else "$markdown\n\n$linkDefinitions").requireLimitedDepth()
    }

    private fun asHeading(markdown: String): String = "${"#".repeat(INLINE_LEVEL)} $markdown"

    private fun excerpt(node: Node): String = node.chars
        .toString()
        .trim()
        .lines()
        .first()
        .take(EXCERPT_LENGTH)

    /** Text of the block without code. */
    private fun plainText(block: Node): String = block.descendants
        .filter { (it is Text && it.parent !is Code) || it is SoftLineBreak }
        .joinToString("") { it.chars.toString() }

    /** Reason: the same method of flexmark reads the whole text again for each node. */
    private class LineNumbers(
        markdown: String,
        private val firstLine: Int
    ) {
        private val lineEnds = markdown.indices.filter { markdown[it] == '\n' }

        fun at(offset: Int): Int = firstLine + lineEnds.binarySearch(offset).let { if (it >= 0) it else -it - 1 }
    }

    private object ClassProviderFactory : IndependentAttributeProviderFactory() {
        override fun apply(context: LinkResolverContext): AttributeProvider {
            val classes = context.document.get(CLASSES_OF_NODES)
            return AttributeProvider { node, _, attributes -> classes[node]?.let { attributes.addValue("class", it) } }
        }
    }

    companion object {
        /** Classes that can be written as `{.class}`. */
        val CLASSES = listOf("text-box", "text-box-bordered", "text-box-bordered-only", "centered")

        private const val EXCERPT_LENGTH = 60
        private const val INLINE_LEVEL = 3
        private val BRACES = Regex("(?<!\\{)\\{([^{}]*)}(?!})")
        private val CLASSES_OF_NODES = DataKey<Map<Node, String>>("CLASSES_OF_NODES", emptyMap())
    }
}
