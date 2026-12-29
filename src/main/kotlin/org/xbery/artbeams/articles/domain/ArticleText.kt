package org.xbery.artbeams.articles.domain

import java.time.Instant

/**
 * Current text of an article with the time and author of its last change.
 * @author Radek Beran
 */
data class ArticleText(
    val bodyEdited: String,
    val editor: String?,
    /** Null when it is not known (the text was not changed since the archive exists). */
    val changed: Instant?,
    val changedBy: String?
) {
    /**
     * Reason: Browsers send line ends as CRLF and the edit form trims values, imported texts have LF and an empty line at the end.
     * Such a difference is not a change of the text, otherwise a save of metadata would make the text look new.
     */
    fun isSameAs(otherText: String): Boolean = normalize(bodyEdited) == normalize(otherText)

    companion object {
        fun normalize(text: String): String = text.replace("\r\n", "\n").trim()
    }
}
