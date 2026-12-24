package org.xbery.artbeams.web

import org.springframework.stereotype.Service
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.common.seo.SiteIdentity
import org.xbery.artbeams.localisation.repository.LocalisationRepository
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService

/**
 * Finds published content outside of blog that search engines and AI agents should know about.
 * @author Radek Beran
 */
@Service
class PublicContentService(
    private val articleService: ArticleService,
    private val productService: ProductService,
    private val localisationRepository: LocalisationRepository
) {
    /** Published pages: author story, terms and conditions, personal data protection, cookies. */
    fun findPages(): List<Article> = pageSlugs().mapNotNull { slug -> articleService.findBySlugPublic(slug) }

    fun isPublicPage(slug: String): Boolean = slug in pageSlugs()

    private fun pageSlugs(): List<String> {
        val xlat = localisationRepository.getEntries()
        return listOf(SiteIdentity.AUTHOR_PAGE_URL, xlat["terms-and-conditions.url"], xlat["personal-data.protection.url"], xlat["cookies.url"])
            .mapNotNull { url -> url?.removePrefix("/")?.takeIf { it.isNotBlank() && !it.contains("/") } }
            .distinct()
    }

    /** Products with their published detail pages. Detail page of a product without the article does not exist. */
    fun findProductsWithPages(): List<Pair<Product, Article>> = productService.findProducts().mapNotNull { product ->
        articleService.findBySlugPublic(product.slug)?.let { product to it }
    }

    fun hasDetailPage(product: Product): Boolean = articleService.findBySlugPublic(product.slug) != null

    companion object {
        const val CONTACT_PAGE_URL = "/kontakt"
    }
}
