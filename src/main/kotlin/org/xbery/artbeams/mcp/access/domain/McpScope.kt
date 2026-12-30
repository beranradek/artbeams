package org.xbery.artbeams.mcp.access.domain

/**
 * Part of the administration that a user can allow to an agent. It never gives more than the user can do.
 * @author Radek Beran
 */
enum class McpScope(
    val value: String,
    val description: String
) {
    ARTICLES_READ("articles:read", "Read articles and the history of their texts"),
    ARTICLES_WRITE("articles:write", "Create drafts of articles, change drafts and public articles"),
    MEDIA_READ("media:read", "See the list of files in the media gallery"),
    MEDIA_WRITE("media:write", "Upload images and files"),
    LOCALISATIONS_READ("localisations:read", "Read localisations (texts of the website)"),
    LOCALISATIONS_WRITE("localisations:write", "Create and change localisations"),
    PRODUCTS_READ("products:read", "Read products, their FAQs and testimonials"),
    PRODUCTS_WRITE("products:write", "Create and change products (also prices), their FAQs and testimonials"),
    COURSES_READ("courses:read", "Read courses"),
    COURSES_WRITE("courses:write", "Create and change courses"),
    EMAILS_READ("emails:read", "Read e-mail templates and e-mail workflows"),
    EMAILS_WRITE("emails:write", "Create and change e-mail templates and e-mail workflows");

    companion object {
        val VALUES: Set<String> = entries.map { it.value }.toSet()

        fun fromValue(value: String): McpScope? = entries.find { it.value == value }
    }
}
