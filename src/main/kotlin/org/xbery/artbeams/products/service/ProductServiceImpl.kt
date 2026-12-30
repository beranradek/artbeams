package org.xbery.artbeams.products.service

import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.xbery.artbeams.articles.repository.ArticleRepository
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.context.OperationCtx
import org.xbery.artbeams.common.error.InvalidInputException
import org.xbery.artbeams.products.domain.EditedProduct
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.domain.ProductSavedEvent
import org.xbery.artbeams.products.repository.ProductRepository
import org.xbery.artbeams.search.service.SearchIndexer

/**
 * @author Radek Beran
 */
@Service
class ProductServiceImpl(
    private val productRepository: ProductRepository,
    private val articleRepository: ArticleRepository,
    private val searchIndexer: SearchIndexer,
    private val eventPublisher: ApplicationEventPublisher
) : ProductService {
    private val logger: Logger = LoggerFactory.getLogger(this::class.java)

    override fun findProducts(): List<Product> = productRepository.findProducts()

    override fun saveProduct(edited: EditedProduct, ctx: OperationCtx): Product? = try {
        val userId = ctx.loggedUser?.id ?: AssetAttributes.EMPTY_ID
        val updatedProduct = if (edited.id == AssetAttributes.EMPTY_ID) {
            val product = Product.Empty.updatedWith(edited, userId)
            requireFreeSlug(product.slug)
            productRepository.create(product)
        } else {
            val product = productRepository.requireById(edited.id)
            val changed = product.updatedWith(edited, userId)
            if (changed.slug != product.slug) requireFreeSlug(changed.slug)
            productRepository.update(changed)
        }

        // Update search index
        searchIndexer.indexProduct(updatedProduct)
        eventPublisher.publishEvent(ProductSavedEvent(updatedProduct))

        updatedProduct
    } catch (ex: Exception) {
        logger.error("Update of Product ${edited.id} finished with error ${ex.message}", ex)
        throw ex
    }

    /** Reason: the address of an article with the slug of a product redirects to the product, and two products with one slug have no page. */
    private fun requireFreeSlug(slug: String) {
        if (productRepository.existsWithSlug(slug)) throw InvalidInputException("Another product has the slug $slug.")
        if (articleRepository.existsPublicOrScheduled(slug)) {
            throw InvalidInputException(
                "A public article has the slug $slug, its address would redirect to the product. Use another slug. " +
                    "If the article is the text of the page of this product, change it to a draft, save the product and publish the article again."
            )
        }
    }

    override fun findBySlug(slug: String): Product? = productRepository.findBySlug(slug)

    override fun requireBySlug(slug: String): Product = productRepository.requireBySlug(slug)
}
