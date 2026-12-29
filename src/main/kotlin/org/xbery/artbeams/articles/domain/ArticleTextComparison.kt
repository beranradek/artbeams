package org.xbery.artbeams.articles.domain

/**
 * Differences between an archived and the current text of an article.
 * @author Radek Beran
 */
data class ArticleTextComparison(
    val lines: List<DiffLine>
) {
    val identical: Boolean = lines.all { it.type == DiffLineType.UNCHANGED || it.type == DiffLineType.SKIPPED }
    val addedCount: Int = lines.count { it.type == DiffLineType.ADDED }
    val removedCount: Int = lines.count { it.type == DiffLineType.REMOVED }
}

enum class DiffLineType {
    UNCHANGED,

    /** Only in the archived text. */
    REMOVED,

    /** Only in the current text. */
    ADDED,

    /** Place of more unchanged lines that are not listed. */
    SKIPPED
}

data class DiffLine(
    val type: DiffLineType,
    val parts: List<DiffPart>,
    /** Number of lines represented by a line of type SKIPPED. */
    val skippedCount: Int = 0
)

/** Part of a line, changed = highlighted difference inside of the line. */
data class DiffPart(
    val text: String,
    val changed: Boolean
)
