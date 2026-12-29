package org.xbery.artbeams.articles.domain

import java.time.Instant

/**
 * Former text of an article, stored before a newer text replaced it. It never changes.
 * @author Radek Beran
 */
data class ArchivedArticleText(
    val info: ArchivedArticleTextInfo,
    /** Text in editing format (e.g. in markdown). */
    val bodyEdited: String
)

/**
 * Archived text without the text itself, for lists.
 * @author Radek Beran
 */
data class ArchivedArticleTextInfo(
    val id: String,
    val articleId: String,
    /** Format of the text (markdown, html), needed to render it after a restore. */
    val editor: String?,
    /** Time when the text was written, null when it is not known (texts older than the archive). */
    val validFrom: Instant?,
    /** Time when the text was replaced and archived. */
    val validTo: Instant,
    /** User who wrote the text, null when it is not known. */
    val authorId: String?,
    /** User who replaced the text. */
    val replacedBy: String,
    /** Number of characters. */
    val size: Int
)
