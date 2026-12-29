package org.xbery.artbeams.blocks.service

import com.vladsch.flexmark.util.ast.Document
import com.vladsch.flexmark.util.ast.Node

private const val MAX_DEPTH = 100

private class NestedTooDeepException : RuntimeException()

/**
 * Runs work with Markdown and returns [fallback] when the text is nested too deep, for example a line with 1000 characters ">".
 *
 * Reason: flexmark is recursive and has no limit. One strange text must not break a page. The parser itself can also fail,
 * and there is no simple check before it that would find all such texts.
 */
internal fun <T> withDepthLimit(fallback: () -> T, action: () -> T): T = try {
    action()
} catch (_: NestedTooDeepException) {
    fallback()
} catch (_: StackOverflowError) {
    fallback()
}

/** Has to be called inside [withDepthLimit]. The limit is fixed, so rendering and validation always agree. */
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
