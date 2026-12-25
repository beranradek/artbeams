package org.xbery.artbeams.search.service

import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.cache.annotation.CacheEvict
import org.springframework.stereotype.Service
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.repository.ArticleRepository
import org.xbery.artbeams.categories.domain.Category
import org.xbery.artbeams.categories.repository.CategoryRepository
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.repository.ProductRepository
import org.xbery.artbeams.search.domain.EntityType
import org.xbery.artbeams.search.domain.SearchIndexEntry
import org.xbery.artbeams.search.repository.SearchIndexRepository
import java.util.UUID

/**
 * Service for indexing entities into the search index.
 * Handles creating, updating, and deleting search index entries.
 * @author Radek Beran
 */
@Service
// Reason: Without the eviction, new and changed entities would be missing in cached results until the application restarts.
@CacheEvict(cacheNames = [SearchService.SEARCH_RESULTS_CACHE_NAME, SearchService.SEARCH_SUGGESTIONS_CACHE_NAME], allEntries = true)
class SearchIndexer(
    private val searchIndexRepository: SearchIndexRepository,
    private val articleRepository: ArticleRepository,
    private val categoryRepository: CategoryRepository,
    private val productRepository: ProductRepository
) {
    protected val logger: Logger = LoggerFactory.getLogger(this::class.java)

    /**
     * Index an article in the search index.
     */
    fun indexArticle(article: Article) {
        if (article.draft) {
            // Drafts must not appear in public search.
            searchIndexRepository.deleteByEntity(EntityType.ARTICLE, article.id)
            return
        }
        // Articles assigned to a course should not be publicly searchable/indexed
        // They are part of course content and must not appear in public search results.
        if (!article.courseId.isNullOrBlank()) {
            searchIndexRepository.deleteByEntity(EntityType.ARTICLE, article.id)
            return
        }
        indexEntity(
            entityType = EntityType.ARTICLE,
            entityId = article.id,
            entityName = "article"
        ) { existingId ->
            createArticleIndexEntry(article, existingId)
        }
    }

    fun deleteArticle(articleId: String) {
        searchIndexRepository.deleteByEntity(EntityType.ARTICLE, articleId)
    }

    /**
     * Index a category in the search index.
     */
    fun indexCategory(category: Category) {
        indexEntity(
            entityType = EntityType.CATEGORY,
            entityId = category.id,
            entityName = "category"
        ) { existingId ->
            createCategoryIndexEntry(category, existingId)
        }
    }

    /**
     * Index a product in the search index.
     */
    fun indexProduct(product: Product) {
        indexEntity(
            entityType = EntityType.PRODUCT,
            entityId = product.id,
            entityName = "product"
        ) { existingId ->
            createProductIndexEntry(product, existingId)
        }
    }

    /**
     * Common indexing logic to avoid code duplication.
     */
    private fun indexEntity(
        entityType: EntityType,
        entityId: String,
        entityName: String,
        entryCreator: (String?) -> SearchIndexEntry
    ) {
        try {
            val existing = searchIndexRepository.findByEntity(entityType, entityId)
            val entry = entryCreator(existing?.id)

            if (existing != null) {
                searchIndexRepository.update(entry)
                logger.debug("Updated search index for $entityName: $entityId")
            } else {
                searchIndexRepository.create(entry)
                logger.debug("Created search index for $entityName: $entityId")
            }
        } catch (e: Exception) {
            logger.error("Failed to index $entityName $entityId: ${e.message}", e)
        }
    }

    /**
     * Delete search index entry for an entity.
     */
    fun deleteIndex(entityType: EntityType, entityId: String) {
        try {
            searchIndexRepository.deleteByEntity(entityType, entityId)
            logger.debug("Deleted search index for $entityType: $entityId")
        } catch (e: Exception) {
            logger.error("Failed to delete search index for $entityType $entityId: ${e.message}", e)
        }
    }

    /**
     * Reindex all entities.
     * This should be run nightly or on-demand to ensure search index is up-to-date.
     */
    fun reindexAll() {
        logger.info("Starting full reindex of search data")
        try {
            val startTime = System.currentTimeMillis()

            // Delete all existing entries
            searchIndexRepository.deleteAll()
            logger.info("Cleared existing search index")

            // Reindex all articles
            val articles = articleRepository.findLatest(10000) // Get all articles
            articles.forEach { article ->
                try {
                    // Skip course-assigned articles - they must not be in public index
                    if (!article.courseId.isNullOrBlank()) {
                        // Ensure any existing index entry is removed
                        searchIndexRepository.deleteByEntity(EntityType.ARTICLE, article.id)
                        return@forEach
                    }
                    val entry = createArticleIndexEntry(article, null)
                    searchIndexRepository.create(entry)
                } catch (e: Exception) {
                    logger.error("Failed to reindex article ${article.id}: ${e.message}")
                }
            }
            logger.info("Reindexed ${articles.size} articles")

            // Reindex all categories
            val categories = categoryRepository.findCategories()
            categories.forEach { category ->
                try {
                    val entry = createCategoryIndexEntry(category, null)
                    searchIndexRepository.create(entry)
                } catch (e: Exception) {
                    logger.error("Failed to reindex category ${category.id}: ${e.message}")
                }
            }
            logger.info("Reindexed ${categories.size} categories")

            // Reindex all products
            val products = productRepository.findProducts()
            products.forEach { product ->
                try {
                    val entry = createProductIndexEntry(product, null)
                    searchIndexRepository.create(entry)
                } catch (e: Exception) {
                    logger.error("Failed to reindex product ${product.id}: ${e.message}")
                }
            }
            logger.info("Reindexed ${products.size} products")

            val duration = System.currentTimeMillis() - startTime
            logger.info("Full reindex completed in ${duration}ms. Total entries: ${articles.size + categories.size + products.size}")
        } catch (e: Exception) {
            logger.error("Full reindex failed: ${e.message}", e)
            throw e
        }
    }

    private fun createArticleIndexEntry(article: Article, existingId: String?): SearchIndexEntry = SearchIndexEntry(
        id = existingId ?: UUID.randomUUID().toString(),
        entityType = EntityType.ARTICLE,
        entityId = article.id,
        title = article.title,
        description = article.perex,
        keywords = article.keywords,
        slug = article.slug,
        searchVector = null, // Will be generated by database
        metadata = mapOf(
            "image" to article.image,
            "showOnBlog" to article.showOnBlog,
            "draft" to article.draft
        ),
        validFrom = article.validFrom,
        validTo = article.validTo,
        created = article.created,
        modified = article.modified
    )

    private fun createCategoryIndexEntry(category: Category, existingId: String?): SearchIndexEntry = SearchIndexEntry(
        id = existingId ?: UUID.randomUUID().toString(),
        entityType = EntityType.CATEGORY,
        entityId = category.id,
        title = category.title,
        description = category.description,
        keywords = "",
        slug = category.slug,
        searchVector = null, // Will be generated by database
        metadata = emptyMap(),
        validFrom = category.validFrom,
        validTo = category.validTo,
        created = category.created,
        modified = category.modified
    )

    private fun createProductIndexEntry(product: Product, existingId: String?): SearchIndexEntry {
        val description = product.subtitle ?: ""

        return SearchIndexEntry(
            id = existingId ?: UUID.randomUUID().toString(),
            entityType = EntityType.PRODUCT,
            entityId = product.id,
            title = product.title,
            description = description,
            keywords = "",
            slug = product.slug,
            searchVector = null, // Will be generated by database
            metadata = mapOf(
                "image" to product.image,
                "listingImage" to product.listingImage,
                "priceRegular" to product.priceRegular.price.toString(),
                "priceDiscounted" to product.priceDiscounted?.price?.toString()
            ),
            validFrom = null, // Products don't have validity period
            validTo = null,
            created = product.created,
            modified = product.modified
        )
    }
}
