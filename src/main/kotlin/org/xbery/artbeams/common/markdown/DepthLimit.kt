package org.xbery.artbeams.common.markdown

import com.vladsch.flexmark.util.ast.Document
import com.vladsch.flexmark.util.ast.Node
import org.slf4j.LoggerFactory

internal const val MAX_DEPTH = 100

internal class NestedTooDeepException : RuntimeException()

/** Beginning of a line with so many lists or quotes in each other. */
private val DEEP_LINE = Regex("(?:[ \\t]*+(?:>|(?:[-*+]|\\d{1,9}+[.)])[ \\t])){$MAX_DEPTH}")

private val logger = LoggerFactory.getLogger("org.xbery.artbeams.common.markdown.DepthLimit")

/**
 * Runs work with Markdown and returns [fallback] when the text cannot be processed, mostly because it is nested too deep, for example
 * a line with 1000 characters ">".
 *
 * Reason: flexmark is recursive, has no limit and throws for some rare texts. One strange text must not break a page. The parser
 * itself can also fail, and there is no simple check before it that would find all such texts.
 */
internal fun <T> withFallback(fallback: () -> T, action: () -> T): T = try {
    action()
} catch (_: NestedTooDeepException) {
    fallback()
} catch (_: StackOverflowError) {
    fallback()
} catch (ex: RuntimeException) {
    logger.warn("Markdown cannot be processed, its source is used: ${ex.javaClass.name}", ex)
    fallback()
}

/** Has to be called before parsing. Throws [NestedTooDeepException]. Reason: the time of parsing grows quickly with the depth of one line. */
internal fun requireLimitedLines(markdown: String) {
    if (markdown.lineSequence().any { DEEP_LINE.matchesAt(it, 0) }) throw NestedTooDeepException()
}

/** Throws [NestedTooDeepException]. The limit is fixed, so rendering and validation always agree. */
internal fun Document.requireLimitedDepth(): Document {
    var node: Node? = firstChild
    var depth = 1
    while (node != null) {
        if (depth > MAX_DEPTH) throw NestedTooDeepException()
        val child = node.firstChild
        if (child != null) {
            node = child
            depth++
        } else {
            while (node != null && node.next == null) {
                node = node.parent
                depth--
            }
            node = node?.next
        }
    }
    return this
}
