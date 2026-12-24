package org.xbery.artbeams.web

import org.springframework.stereotype.Component
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.categories.domain.Category
import org.xbery.artbeams.categories.service.CategoryService
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date

/**
 * Sitemap generating logic.
 * @author Radek Beran
 */
@Component
class SitemapWriter(
    private val articleService: ArticleService,
    private val categoryService: CategoryService,
    private val publicContentService: PublicContentService
) {
    fun writeSitemap(urlBase: String, writer: PrintWriter) {
        writer.println("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        writer.println(
            "<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xsi:schemaLocation=\"http://www.sitemaps.org/schemas/sitemap/0.9 http://www.sitemaps.org/schemas/sitemap/0.9/sitemap.xsd\">"
        )

        // Homepage URL
        writer.println(buildUrl(urlBase, null))

        // Category URLs
        val categories: List<Category> = categoryService.findCategories()
        for (category in categories) {
            writer.println(
                buildUrl(
                    urlBase + "/kategorie/" + category.slug,
                    category.common.modified
                )
            )
        }

        // Article URLs
        val articles: List<Article> = articleService.findLatest(Int.MAX_VALUE)
        for (article in articles) {
            writer.println(
                buildUrl(
                    urlBase + "/" + article.slug,
                    article.modified
                )
            )
        }

        // Pages outside of blog
        writer.println(buildUrl(urlBase + PublicContentService.CONTACT_PAGE_URL, null))
        for (page in publicContentService.findPages()) {
            writer.println(buildUrl("$urlBase/${page.slug}", page.modified))
        }

        // Product URLs
        for ((product, _) in publicContentService.findProductsWithPages()) {
            writer.println(
                buildUrl(
                    urlBase + "/produkt/" + product.slug,
                    product.common.modified
                )
            )
        }
        writer.println("</urlset>")
    }

    private fun buildUrl(url: String, modifiedOpt: Instant?): String {
        val sb = StringBuilder()
        sb.append("  <url>")
        sb.append("<loc>$url</loc>")
        modifiedOpt?.let { modified ->
            sb.append("<lastmod>" + SitemapDateFormat.format(Date(modified.toEpochMilli())) + "</lastmod>")
        }
        sb.append("<changefreq>daily</changefreq><priority>0.8</priority>")
        sb.append("</url>")
        return sb.toString()
    }

    companion object {
        // Use calendar year (yyyy), not week-based year (YYYY).
        val SitemapDateFormat = SimpleDateFormat("yyyy-MM-dd")
    }
}
