package org.xbery.artbeams.blocks.service

import com.vladsch.flexmark.ast.AutoLink
import com.vladsch.flexmark.ast.FencedCodeBlock
import com.vladsch.flexmark.ast.Heading
import com.vladsch.flexmark.ast.Image
import com.vladsch.flexmark.ast.ImageRef
import com.vladsch.flexmark.ast.Link
import com.vladsch.flexmark.ast.LinkRef
import com.vladsch.flexmark.ast.ListItem
import com.vladsch.flexmark.ast.MailLink
import com.vladsch.flexmark.ast.Paragraph
import com.vladsch.flexmark.ast.RefNode
import com.vladsch.flexmark.ast.SoftLineBreak
import com.vladsch.flexmark.ast.Text
import com.vladsch.flexmark.util.ast.Document
import com.vladsch.flexmark.util.ast.Node
import com.vladsch.flexmark.util.sequence.BasedSequence
import org.xbery.artbeams.blocks.domain.ImageSources
import org.xbery.artbeams.blocks.domain.LinkTargets

/** Rules of [StrictMarkdown] for nodes of a parsed text. Rendering and validation use the same rules. */
internal object MarkdownNodes {
    private val CODE_LANGUAGE = Regex("[A-Za-z0-9_+#.-]+")

    fun imageSource(node: Node, document: Document): String? = when (node) {
        is Image -> node.url.unescape()
        is ImageRef -> node.address(document)
        else -> null
    }

    fun linkAddress(node: Node, document: Document): String? = when (node) {
        is Link -> node.url.unescape()
        is LinkRef -> node.address(document)
        is AutoLink -> node.url.unescape()
        is MailLink -> "mailto:${node.text.unescape()}"
        else -> null
    }

    /** `[text][name]` without a definition of the name. `[text]` alone is an ordinary text. */
    fun isWithoutDefinition(node: Node, document: Document): Boolean =
        node is RefNode && !node.text.isBlank && !node.reference.isBlank && node.getReferenceNode(document) == null

    fun hasWrongLanguage(node: Node): Boolean =
        node is FencedCodeBlock && !node.info.isBlank && !CODE_LANGUAGE.matches(
            node.info
                .trim()
                .toString()
                .substringBefore(' ')
        )

    /** Leaves out everything that must not get to a page. Text of a link stays. */
    fun removeForbidden(node: Node, document: Document) {
        when {
            imageSource(node, document)?.let { ImageSources.isAllowed(it) } == false -> node.unlink()
            linkAddress(node, document)?.let { LinkTargets.isAllowed(it) } == false -> replaceByText(node)
            hasWrongLanguage(node) -> (node as FencedCodeBlock).info = BasedSequence.NULL
        }
    }

    private fun replaceByText(link: Node) {
        val content = link.children.toList().ifEmpty { listOf(Text((link as? AutoLink)?.text ?: link.chars)) }
        content.forEach {
            it.unlink()
            link.insertBefore(it)
        }
        link.unlink()
    }

    private fun RefNode.address(document: Document): String? = getReferenceNode(document)?.url?.unescape()

    /**
     * Reads `{.class}` at the end of a paragraph or heading and removes it from the text.
     * When it is not exactly an allowed one, it stays in the text.
     */
    fun takeClasses(node: Node): List<String> {
        if (node !is Paragraph && node !is Heading) return emptyList()
        // Reason: such a paragraph is printed without its element, so the class would be lost.
        if (node is Paragraph && (node.parent as? ListItem)?.isParagraphInTightListItem(node) == true) return emptyList()
        val last = node.lastChild as? Text ?: return emptyList()
        val text = last.chars.toString()
        val start = text.lastIndexOf('{')
        val classes = readClasses(text, start)
        val before = text.take(maxOf(start, 0)).trimEnd()
        // Reason: a class without a text would make an empty box.
        if (classes.isEmpty() || (before.isEmpty() && last.previous == null)) return emptyList()
        if (before.isNotEmpty()) {
            last.chars = last.chars.subSequence(0, before.length)
        } else {
            (last.previous as? SoftLineBreak)?.unlink()
            last.unlink()
        }
        return classes
    }

    private fun readClasses(text: String, start: Int): List<String> {
        val isSeparated = start == 0 || (start > 0 && text[start - 1].isWhitespace())
        val end = text.trimEnd()
        if (!isSeparated || !end.endsWith('}')) return emptyList()
        val names = end.substring(start + 1, end.length - 1).trimStart()
        if (!names.startsWith('.')) return emptyList()
        val classes = names.drop(1).split('.').map { it.trimEnd() }
        // Reason: constants are returned, a text of the author never gets to an attribute.
        return classes.map { name -> StrictMarkdown.CLASSES.firstOrNull { it == name } ?: return emptyList() }
    }
}
