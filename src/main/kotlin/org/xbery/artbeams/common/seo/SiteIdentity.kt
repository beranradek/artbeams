package org.xbery.artbeams.common.seo

import org.xbery.artbeams.common.html.HtmlUtils
import org.xbery.artbeams.common.json.ObjectMappers

/**
 * The organization and the author behind the website as Schema.org nodes. All pages describe them with the same `@id`,
 * so search engines and AI agents connect articles, the author page and social profiles together.
 *
 * Values come from localisations. A property without a value is left out.
 * @param siteUrl URL of the website without trailing slash
 * @author Radek Beran
 */
class SiteIdentity(
    private val siteUrl: String,
    private val xlat: Map<String, String>
) {
    val siteName: String = xlat["website.name"] ?: DEFAULT_SITE_NAME
    val logoUrl: String = siteUrl + (xlat["logo.img.src"] ?: "/media/favicon.ico")

    val organization: Map<String, Any?> = node(
        "@type" to "Organization",
        "@id" to "$siteUrl/#organization",
        "name" to siteName,
        "url" to siteUrl,
        "logo" to mapOf("@type" to "ImageObject", "url" to logoUrl),
        "description" to sentences("website.description", "website.disclaimer"),
        "email" to text("contact.email"),
        "sameAs" to ORGANIZATION_PROFILE_KEYS.mapNotNull { profileUrl(xlat[it]) }
    )

    val person: Map<String, Any?> = node(
        "@type" to "Person",
        "@id" to "$siteUrl/#author",
        "name" to (text("author.name") ?: siteName),
        "url" to siteUrl + AUTHOR_PAGE_URL,
        "image" to xlat["author.img.src"]?.takeIf { it.isNotBlank() }?.let { if (it.startsWith("/")) siteUrl + it else it },
        "jobTitle" to text("author.jobTitle"),
        "description" to (text("author.bio") ?: text("author.about")),
        "knowsAbout" to list("author.knowsAbout"),
        "affiliation" to mapOf("@id" to "$siteUrl/#organization"),
        "sameAs" to list("author.profiles").mapNotNull { profileUrl(it) }
    )

    /** Organization and author for the homepage. */
    fun toJsonLd(): String = toJson(mapOf("@context" to SCHEMA, "@graph" to listOf(organization, person)))

    /** Page about the author. */
    fun profilePageJsonLd(pageName: String, created: String, modified: String): String = toJson(
        mapOf(
            "@context" to SCHEMA,
            "@type" to "ProfilePage",
            "name" to pageName,
            "url" to siteUrl + AUTHOR_PAGE_URL,
            "dateCreated" to created,
            "dateModified" to modified,
            "inLanguage" to "cs-CZ",
            "mainEntity" to person,
            "publisher" to organization
        )
    )

    private fun node(vararg properties: Pair<String, Any?>): Map<String, Any?> = properties
        .filter { (_, value) -> value != null && value != "" && value != emptyList<Any>() }
        .toMap()

    private fun text(key: String): String? = xlat[key]
        ?.let { HtmlUtils.stripHtmlTags(it).replace(WHITESPACE, " ").trim() }
        ?.takeIf { it.isNotEmpty() && it != UNFILLED_VALUE }

    private fun sentences(vararg keys: String): String =
        keys.mapNotNull { text(it) }.joinToString(" ") { if (it.last() in ".!?") it else "$it." }

    private fun list(key: String): List<String> = text(key)
        .orEmpty()
        .split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    private fun profileUrl(value: String?): String? = value?.trim()?.takeIf { it.startsWith("https://") }

    companion object {
        const val AUTHOR_PAGE_URL = "/muj-pribeh"
        private const val DEFAULT_SITE_NAME = "ArtBeams"
        private const val SCHEMA = "https://schema.org"

        /** Value of localisations that are delivered with the application and wait for filling in. */
        private const val UNFILLED_VALUE = "???"

        /** The same links as in the footer. */
        private val ORGANIZATION_PROFILE_KEYS = listOf("fb.page.url", "instagram.url", "twitter.url", "youtube.url")
        private val WHITESPACE = Regex("[\\s\\u00A0]+")

        /** Converts a node to JSON that can be printed into a script element. */
        internal fun toJson(node: Map<String, Any?>): String =
            ObjectMappers.DEFAULT_MAPPER.writeValueAsString(node).replace("<", "\\u003c")
    }
}
