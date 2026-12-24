package org.xbery.artbeams.web

import org.springframework.stereotype.Service
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.categories.service.CategoryService
import org.xbery.artbeams.common.html.HtmlUtils
import org.xbery.artbeams.localisation.repository.LocalisationRepository
import org.xbery.artbeams.products.service.ProductService

/**
 * Generates the guide to the website for AI agents from published content, in the format of https://llmstxt.org:
 * H1 with name of the website, summary in a blockquote, H2 sections with lists of Markdown links.
 * @author Radek Beran
 */
@Service
class LlmsTxtGenerator(
    private val articleService: ArticleService,
    private val categoryService: CategoryService,
    private val productService: ProductService,
    private val publicContentService: PublicContentService,
    private val localisationRepository: LocalisationRepository
) {
    /**
     * @param siteUrl URL of the website without trailing slash
     * @param full whether to append texts of all articles
     */
    fun generate(siteUrl: String, full: Boolean): String {
        val xlat = localisationRepository.getEntries()
        // Reason: Only info attributes are loaded here, without bodies of articles
        val articles = articleService.findLatest(Int.MAX_VALUE)
        return buildString {
            appendLine("# ${plainText(xlat["website.title"]).ifEmpty { DEFAULT_SITE_NAME }}")
            appendParagraph(plainText(xlat["website.description"]), "> ")
            appendParagraph(plainText(xlat["website.disclaimer"]))

            appendSection("Články", articles.map { link(it.title, "$siteUrl/${it.slug}", it.perex) })
            appendSection(
                "Produkty",
                publicContentService.findProductsWithPages().map { (product, article) ->
                    val description = plainText(product.subtitle).ifEmpty { plainText(article.perex) }
                    val state = if (productService.isAvailable(product)) "" else " (připravuje se, zatím není v prodeji)"
                    link(product.title, "$siteUrl/produkt/${product.slug}", "$description$state")
                }
            )
            appendSection(
                "Rubriky",
                categoryService.findCategories().map { link(it.title, "$siteUrl/kategorie/${it.slug}", it.description) }
            )
            appendSection(
                "Stránky",
                publicContentService.findPages().map { link(it.title, "$siteUrl/${it.slug}", it.perex) } +
                    link("Kontakt", siteUrl + PublicContentService.CONTACT_PAGE_URL, null)
            )
            appendSection(
                "Optional",
                listOf(
                    link("Úplné texty článků", "$siteUrl/llms-full.txt", null),
                    link("RSS", "$siteUrl/feed.xml", null),
                    link("Mapa webu", "$siteUrl/sitemap.xml", null)
                )
            )

            if (full) {
                appendLine()
                appendLine("## Texty článků")
                articles.mapNotNull { articleService.findBySlugPublic(it.slug) }.forEach { article ->
                    appendLine()
                    appendLine("### ${plainText(article.title)}")
                    appendParagraph("URL: $siteUrl/${article.slug}")
                    appendParagraph(HtmlUtils.stripHtmlTags(article.body).replace(BLANK_LINES, "\n\n").trim())
                }
            }
        }
    }

    private fun StringBuilder.appendSection(title: String, links: List<String>) {
        if (links.isNotEmpty()) {
            appendLine()
            appendLine("## $title")
            appendLine()
            links.forEach { appendLine(it) }
        }
    }

    private fun StringBuilder.appendParagraph(text: String, prefix: String = "") {
        if (text.isNotEmpty()) {
            appendLine()
            appendLine(prefix + text)
        }
    }

    private fun link(title: String, url: String, description: String?): String {
        val linkText = plainText(title).replace("[", "\\[").replace("]", "\\]")
        val note = plainText(description)
        return if (note.isEmpty()) "- [$linkText]($url)" else "- [$linkText]($url): $note"
    }

    /** One line of text without HTML tags. */
    private fun plainText(text: String?): String = HtmlUtils.stripHtmlTags(text.orEmpty()).replace(WHITESPACE, " ").trim()

    companion object {
        private const val DEFAULT_SITE_NAME = "ArtBeams"
        private val WHITESPACE = Regex("[\\s\\u00A0]+")
        private val BLANK_LINES = Regex("(\\s*\\n){3,}")
    }
}
