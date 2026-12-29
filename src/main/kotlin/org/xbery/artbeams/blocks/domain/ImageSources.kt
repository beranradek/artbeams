package org.xbery.artbeams.blocks.domain

/** Places from which images can be used in a text with blocks. */
object ImageSources {
    const val DESCRIPTION = "an image from /media/ or /static/images/, its address must not have spaces, quotation marks and the character &"

    // Reason: "&" is not here, because an entity in the address can be a dot for a browser.
    private val ALLOWED = Regex("/(media|static/images)/[\\p{L}\\p{M}\\p{N}_.,~()+%=?#@!:/-]+")

    // Reason: a browser takes also an encoded dot as a dot, so the address could leave the allowed folder.
    private val PARENT_FOLDER = Regex("(\\.|%2e){2}", RegexOption.IGNORE_CASE)

    fun isAllowed(url: String): Boolean = ALLOWED.matches(url) && !PARENT_FOLDER.containsMatchIn(url)
}
