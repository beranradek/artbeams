package org.xbery.artbeams.blocks.domain

/** Addresses to which a text with blocks can link. */
object LinkTargets {
    const val DESCRIPTION = "https://, http://, mailto:, /page or #part"

    // Reason: an address with // at the beginning leads to another server. Browsers leave out line ends and tabs and take \ as /.
    private val ALLOWED = Regex("(?i:https?://|mailto:|/(?!/)|#)[^\\p{Z}\\p{Cc}\\\\<>\"]*")

    // Reason: such an entity would be decoded once more by the browser.
    private val ENTITY = Regex("&(#|[A-Za-z0-9]{1,40};)")

    fun isAllowed(url: String): Boolean = ALLOWED.matches(url) && !ENTITY.containsMatchIn(url)
}
