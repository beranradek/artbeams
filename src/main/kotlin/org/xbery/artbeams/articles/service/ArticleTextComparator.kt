package org.xbery.artbeams.articles.service

import com.github.difflib.DiffUtils
import com.github.difflib.algorithm.myers.MyersDiffWithLinearSpace
import org.xbery.artbeams.articles.domain.ArticleText
import org.xbery.artbeams.articles.domain.ArticleTextComparison
import org.xbery.artbeams.articles.domain.DiffLine
import org.xbery.artbeams.articles.domain.DiffLineType
import org.xbery.artbeams.articles.domain.DiffPart

/**
 * Compares source texts of articles by lines, and changed lines by words (a paragraph of an article is one long line).
 * @author Radek Beran
 */
object ArticleTextComparator {
    /** Unchanged lines shown around each change. */
    private const val CONTEXT_LINES = 3

    /** Lines with more words are compared only as a whole, comparison of words would be too slow. */
    private const val MAX_WORDS = 5000

    /** Lines with less common text are different lines, highlighting of single words would only make them hard to read. */
    private const val MIN_COMMON_RATIO = 0.3

    private val WORD_PATTERN = Regex("""[\p{L}\p{N}]+|\s+|[^\p{L}\p{N}\s]""")

    fun compare(archivedText: String, currentText: String): ArticleTextComparison {
        val archived = ArticleText.normalize(archivedText).split("\n")
        val current = ArticleText.normalize(currentText).split("\n")
        val lines = mutableListOf<DiffLine>()
        var position = 0
        val changes = findChanges(archived, current)
        changes.forEachIndexed { index, change ->
            lines += unchanged(archived.subList(position, change.old.first), contextBefore = index > 0, contextAfter = true)
            lines += changed(archived.slice(change.old), current.slice(change.new))
            position = change.old.last + 1
        }
        lines += unchanged(archived.subList(position, archived.size), contextBefore = changes.isNotEmpty(), contextAfter = false)
        return ArticleTextComparison(lines)
    }

    /** Replacement of items on old positions by items on new positions. An empty range is a pure addition or removal. */
    private class Change(
        val old: IntRange,
        val new: IntRange
    )

    private fun findChanges(old: List<String>, new: List<String>): List<Change> {
        val changes = mutableListOf<Change>()
        // Reason: the algorithm returns a replacement as several additions and removals without anything unchanged between them.
        DiffUtils.diff(old, new, MyersDiffWithLinearSpace<String>()).deltas.sortedBy { it.source.position }.forEach { delta ->
            val previous = changes.lastOrNull()
            val oldEnd = delta.source.position + delta.source.size()
            if (previous != null && previous.old.last + 1 == delta.source.position) {
                val newEnd = previous.new.last + 1 + delta.target.size()
                changes[changes.lastIndex] = Change(previous.old.first until oldEnd, previous.new.first until newEnd)
            } else {
                // Unchanged items have the same count in both texts, so the position in the new text follows from the previous change.
                val newStart = delta.source.position + (previous?.let { it.new.last - it.old.last } ?: 0)
                changes += Change(delta.source.position until oldEnd, newStart until newStart + delta.target.size())
            }
        }
        return changes
    }

    private fun unchanged(lines: List<String>, contextBefore: Boolean, contextAfter: Boolean): List<DiffLine> {
        val before = if (contextBefore) CONTEXT_LINES else 0
        val after = if (contextAfter) CONTEXT_LINES else 0
        val skipped = lines.size - before - after
        // Reason: a note about one skipped line takes the same place as the line.
        if (skipped <= 1) {
            return lines.map { plainLine(DiffLineType.UNCHANGED, it) }
        }
        return lines.take(before).map { plainLine(DiffLineType.UNCHANGED, it) } +
            DiffLine(DiffLineType.SKIPPED, emptyList(), skipped) +
            lines.takeLast(after).map { plainLine(DiffLineType.UNCHANGED, it) }
    }

    private fun changed(removed: List<String>, added: List<String>): List<DiffLine> {
        val pairs = removed.zip(added).map { (old, new) -> compareWords(old, new) }
        return removed.mapIndexed { i, line -> pairs.getOrNull(i)?.first ?: plainLine(DiffLineType.REMOVED, line) } +
            added.mapIndexed { i, line -> pairs.getOrNull(i)?.second ?: plainLine(DiffLineType.ADDED, line) }
    }

    private fun compareWords(old: String, new: String): Pair<DiffLine, DiffLine>? {
        val oldWords = words(old) ?: return null
        val newWords = words(new) ?: return null
        val changes = findChanges(oldWords, newWords)
        val removedLength = changes.sumOf { change -> oldWords.slice(change.old).sumOf { it.length } }
        if (old.length - removedLength < MIN_COMMON_RATIO * maxOf(old.length, new.length)) {
            return null
        }
        return DiffLine(DiffLineType.REMOVED, highlight(oldWords, changes.map { it.old })) to
            DiffLine(DiffLineType.ADDED, highlight(newWords, changes.map { it.new }))
    }

    private fun words(line: String): List<String>? = WORD_PATTERN
        .findAll(line)
        .map { it.value }
        .take(MAX_WORDS + 1)
        .toList()
        .takeIf { it.size <= MAX_WORDS }

    private fun highlight(words: List<String>, changes: List<IntRange>): List<DiffPart> {
        val parts = mutableListOf<DiffPart>()
        var position = 0
        changes.forEach { change ->
            parts += DiffPart(words.subList(position, change.first).joinToString(""), false)
            parts += DiffPart(words.slice(change).joinToString(""), true)
            position = change.last + 1
        }
        parts += DiffPart(words.subList(position, words.size).joinToString(""), false)
        return parts.filter { it.text.isNotEmpty() }
    }

    private fun plainLine(type: DiffLineType, line: String) = DiffLine(type, listOf(DiffPart(line, false)))
}
