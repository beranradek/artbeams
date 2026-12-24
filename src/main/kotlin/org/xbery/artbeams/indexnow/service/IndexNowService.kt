package org.xbery.artbeams.indexnow.service

import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Service
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.common.seo.NoIndexPages
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.web.PublicContentService
import java.net.URI
import java.time.Instant

/**
 * Tells search engines about published and changed pages. Runs in background, a failure is only logged.
 * @author Radek Beran
 */
@Service
class IndexNowService(
    private val config: IndexNowConfig,
    private val api: IndexNowApi,
    private val appConfig: AppConfig,
    private val productService: ProductService,
    private val publicContentService: PublicContentService
) {
    private val logger: Logger = LoggerFactory.getLogger(this::class.java)

    @Async
    fun articleSaved(article: Article) = safely { articlePath(article)?.let { submit(it) } }

    @Async
    fun productSaved(product: Product) = safely {
        if (publicContentService.hasDetailPage(product)) {
            submit(productPath(product.slug))
        }
    }

    /** Path of the public page with the article, null if the article has no page for search engines. */
    private fun articlePath(article: Article): String? {
        val now = Instant.now()
        val published = !article.draft && article.courseId.isNullOrBlank() &&
            !article.validFrom.isAfter(now) && article.validTo?.isBefore(now) != true
        return when {
            !published || NoIndexPages.contains("/${article.slug}") -> null
            productService.findBySlug(article.slug) != null -> productPath(article.slug)
            article.showOnBlog || publicContentService.isPublicPage(article.slug) -> "/${article.slug}"
            else -> null
        }
    }

    private fun productPath(slug: String): String = "/produkt/$slug"

    private fun submit(path: String) {
        val key = config.key ?: return
        val siteUrl = appConfig.requireConfig("web.baseUrl").trimEnd('/')
        val request = IndexNowRequest(URI(siteUrl).host, key, "$siteUrl/$key.txt", listOf(siteUrl + path))
        config.endpoints.forEach { endpoint ->
            // Reason: One search engine out of order must not stop notification of the others
            safely { api.submit(endpoint, request) }
        }
    }

    private fun safely(action: () -> Unit) {
        if (config.key == null) return
        try {
            action()
        } catch (ex: Exception) {
            logger.warn("IndexNow notification failed: ${ex.message}")
        }
    }
}
