package org.xbery.artbeams.products.service

import org.springframework.stereotype.Service
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.common.seo.StructuredDataGenerator
import org.xbery.artbeams.faq.domain.FaqEntityType
import org.xbery.artbeams.faq.service.FaqService
import org.xbery.artbeams.localisation.repository.LocalisationRepository
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.domain.ProductPage

/**
 * Prepares data of public pages of products.
 * @author Radek Beran
 */
@Service
class ProductPageService(
    private val articleService: ArticleService,
    private val faqService: FaqService,
    private val localisationRepository: LocalisationRepository
) {
    /**
     * @param articleSlug slug of the article with the text of the page
     * @param urlBase base URL of the website
     * @return null when the article does not exist or is not public
     */
    fun findPage(product: Product, articleSlug: String, urlBase: String): ProductPage? {
        val article = articleService.findBySlugPublic(articleSlug) ?: return null
        val xlat = localisationRepository.getEntries()
        val siteUrl = urlBase.trimEnd('/')
        val siteName = xlat["website.name"] ?: DEFAULT_SITE_NAME
        val pageUrl = "$siteUrl/produkt/${product.slug}"
        return ProductPage(
            product = product,
            article = article,
            productJsonLd = StructuredDataGenerator.generateProductJsonLd(
                product = product,
                pageUrl = pageUrl,
                description = findDescription(product, article, xlat),
                imageUrl = findImageUrl(product, article, siteUrl),
                siteName = siteName,
                logoUrl = siteUrl + (xlat["logo.img.src"] ?: DEFAULT_LOGO_PATH)
            ),
            breadcrumbJsonLd = StructuredDataGenerator.generateBreadcrumbJsonLd(listOf(siteName to siteUrl, product.title to pageUrl))
        )
    }

    /** The same as [findPage], with questions and answers of the product. */
    fun findPageWithFaqs(product: Product, articleSlug: String, urlBase: String): ProductPage? =
        findPage(product, articleSlug, urlBase)?.let { page ->
            val faqs = faqService.findByEntity(FaqEntityType.PRODUCT, product.id)
            page.copy(
                faqs = faqs,
                faqJsonLd = if (faqs.isEmpty()) null else StructuredDataGenerator.generateFaqJsonLd(faqs.map { it.question to it.answer })
            )
        }

    private fun findDescription(product: Product, article: Article, xlat: Map<String, String>): String =
        product.subtitle?.takeIf { it.isNotBlank() }
            ?: article.perex.takeIf { it.isNotBlank() }
            ?: xlat["website.description"].orEmpty()

    private fun findImageUrl(product: Product, article: Article, siteUrl: String): String? {
        val image = product.image ?: product.listingImage ?: article.image?.let { "/media/$it?size=1200" }
        return when {
            image.isNullOrBlank() -> null
            image.startsWith("http://") || image.startsWith("https://") -> image
            image.startsWith("/") -> siteUrl + image
            else -> "$siteUrl/$image"
        }
    }

    companion object {
        private const val DEFAULT_SITE_NAME = "ArtBeams"
        private const val DEFAULT_LOGO_PATH = "/media/favicon.ico"
    }
}
