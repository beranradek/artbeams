package org.xbery.artbeams.sync.service

import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.cache.annotation.CacheEvict
import org.springframework.stereotype.Service
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.repository.ArticleCategoryRepository
import org.xbery.artbeams.articles.service.ArticleUpdateService
import org.xbery.artbeams.categories.domain.Category
import org.xbery.artbeams.categories.service.CategoryServiceImpl
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.jooq.schema.tables.references.ARTICLES
import org.xbery.artbeams.jooq.schema.tables.references.ARTICLE_CATEGORY
import org.xbery.artbeams.jooq.schema.tables.references.CATEGORIES
import org.xbery.artbeams.jooq.schema.tables.references.LOCALISATION
import org.xbery.artbeams.jooq.schema.tables.references.MEDIA
import org.xbery.artbeams.jooq.schema.tables.references.PRODUCTS
import org.xbery.artbeams.localisation.domain.Localisation
import org.xbery.artbeams.localisation.repository.LocalisationRepository
import org.xbery.artbeams.systemevents.domain.SystemEventType
import org.xbery.artbeams.systemevents.service.SystemEventLogService
import java.sql.DriverManager

/**
 * Service for syncing content from a remote ArtBeams database.
 * @author Radek Beran
 */
@Service
class RemoteDatabaseSyncService(
    private val appConfig: AppConfig,
    private val localDsl: DSLContext,
    private val articleCategoryRepository: ArticleCategoryRepository,
    private val articleUpdateService: ArticleUpdateService,
    private val localisationRepository: LocalisationRepository,
    private val systemEventLogService: SystemEventLogService
) {
    private val logger: Logger = LoggerFactory.getLogger(this::class.java)

    /**
     * Checks if remote database connection is configured.
     */
    fun isRemoteDbConfigured(): Boolean {
        val connectionString = appConfig.findConfig("remote.db.connection")
        return !connectionString.isNullOrBlank()
    }

    /**
     * Syncs categories, products, articles, localizations, and media from remote database to local database.
     * - Categories are matched by slug (not by ID)
     * - Products are matched by slug (not by ID)
     * - Articles are matched by slug (not by ID)
     * - Localizations are matched by key (not by ID)
     * - Media are matched by filename, content type, and size (not by ID)
     * After sync, removes external IDs from all synced articles to prevent unintentional updates to Google Docs.
     *
     * @param userId user who started the sync
     */
    @CacheEvict(
        value = [Article.CACHE_NAME, Category.CacheName, CategoryServiceImpl.ARTICLE_CATEGORIES_CACHE_NAME],
        allEntries = true
    )
    fun syncFromRemoteDatabase(userId: String): SyncResult {
        val connectionString = appConfig.findConfig("remote.db.connection")
        require(!connectionString.isNullOrBlank()) { "Remote database connection is not configured (remote.db.connection)" }

        logger.info("Starting sync from remote database")
        var categoriesCreated = 0
        var categoriesUpdated = 0
        var productsCreated = 0
        var productsUpdated = 0
        var articlesCreated = 0
        var articlesUpdated = 0
        var localisationsCreated = 0
        var localisationsUpdated = 0
        var mediaCreated = 0
        var mediaUpdated = 0

        try {
            // Support both postgres:// and jdbc:postgresql:// connection string formats
            val connection = when {
                connectionString.startsWith("postgres://") -> {
                    // Parse postgres://user:password@host:port/database
                    val withoutScheme = connectionString.removePrefix("postgres://")
                    val (credentials, hostAndDb) = withoutScheme.split("@", limit = 2)
                    val (user, pass) = credentials.split(":", limit = 2)
                    val jdbcUrl = "jdbc:postgresql://$hostAndDb"
                    DriverManager.getConnection(jdbcUrl, user, pass)
                }

                connectionString.startsWith("jdbc:postgresql://") -> {
                    // Already in JDBC format, use as-is
                    DriverManager.getConnection(connectionString)
                }

                else -> {
                    // Assume it's already in correct format or try as-is
                    DriverManager.getConnection(connectionString)
                }
            }

            connection.use { conn ->
                val remoteDsl = DSL.using(conn, localDsl.dialect())

                // Sync categories
                logger.info("Syncing categories from remote database")
                val remoteCategories = remoteDsl.selectFrom(CATEGORIES).fetch()

                // Build mapping from remote category ID to local category ID
                val remoteCategoryIdToLocalId = mutableMapOf<String, String>()

                remoteCategories.forEach { remoteRecord ->
                    val slug = remoteRecord.slug ?: return@forEach
                    val remoteCategoryId = remoteRecord.id ?: return@forEach

                    // Skip empty records that would cause insert errors
                    if (slug.isBlank() || remoteCategoryId.isBlank()) {
                        logger.warn("Skipping category with empty slug or ID")
                        return@forEach
                    }

                    // Find existing local category by slug (not by ID)
                    val existingLocalCategory = localDsl
                        .selectFrom(CATEGORIES)
                        .where(CATEGORIES.SLUG.eq(slug))
                        .fetchOne()

                    if (existingLocalCategory == null) {
                        // Create new category with remote data (including remote ID)
                        try {
                            // Manually map fields to ensure compatibility
                            localDsl
                                .insertInto(CATEGORIES)
                                .set(CATEGORIES.ID, remoteCategoryId)
                                .set(CATEGORIES.SLUG, slug)
                                .set(CATEGORIES.TITLE, remoteRecord.title)
                                .set(CATEGORIES.DESCRIPTION, remoteRecord.description)
                                .set(CATEGORIES.VALID_FROM, remoteRecord.validFrom)
                                .set(CATEGORIES.VALID_TO, remoteRecord.validTo)
                                .set(CATEGORIES.CREATED, remoteRecord.created)
                                .set(CATEGORIES.CREATED_BY, remoteRecord.createdBy)
                                .set(CATEGORIES.MODIFIED, remoteRecord.modified)
                                .set(CATEGORIES.MODIFIED_BY, remoteRecord.modifiedBy)
                                .execute()
                            categoriesCreated++
                            // Map remote ID to itself (since we're using the remote ID as local ID for new categories)
                            remoteCategoryIdToLocalId[remoteCategoryId] = remoteCategoryId
                            logger.debug("Created category: $slug - ${remoteRecord.title}")
                        } catch (e: Exception) {
                            logger.error("Failed to insert category with slug '$slug' and ID '$remoteCategoryId': ${e.message}")
                            logger.debug("Remote record: $remoteRecord")
                            logger.debug("Remote record fields: ${remoteRecord.fields()}")
                            logger.debug("Local table fields: ${CATEGORIES.fields()}")
                            throw e
                        }
                    } else {
                        // Update existing local category (keep local ID, update with remote data)
                        val localCategoryId = existingLocalCategory.id!!
                        localDsl
                            .update(CATEGORIES)
                            .set(CATEGORIES.VALID_FROM, remoteRecord.validFrom)
                            .set(CATEGORIES.VALID_TO, remoteRecord.validTo)
                            .set(CATEGORIES.CREATED, remoteRecord.created)
                            .set(CATEGORIES.CREATED_BY, remoteRecord.createdBy)
                            .set(CATEGORIES.MODIFIED, remoteRecord.modified)
                            .set(CATEGORIES.MODIFIED_BY, remoteRecord.modifiedBy)
                            .set(CATEGORIES.SLUG, remoteRecord.slug)
                            .set(CATEGORIES.TITLE, remoteRecord.title)
                            .set(CATEGORIES.DESCRIPTION, remoteRecord.description)
                            .where(CATEGORIES.ID.eq(localCategoryId))
                            .execute()
                        categoriesUpdated++
                        // Map remote ID to local ID
                        remoteCategoryIdToLocalId[remoteCategoryId] = localCategoryId
                        logger.debug("Updated category: $slug - ${remoteRecord.title}")
                    }
                }

                // Sync products
                logger.info("Syncing products from remote database")
                val remoteProducts = remoteDsl.selectFrom(PRODUCTS).fetch()

                remoteProducts.forEach { remoteRecord ->
                    val slug = remoteRecord.slug ?: return@forEach

                    // Find existing local product by slug (not by ID)
                    val existingLocalProduct = localDsl
                        .selectFrom(PRODUCTS)
                        .where(PRODUCTS.SLUG.eq(slug))
                        .fetchOne()

                    if (existingLocalProduct == null) {
                        // Create new product with remote data (including remote ID)
                        localDsl
                            .insertInto(PRODUCTS)
                            .set(PRODUCTS.ID, remoteRecord.id)
                            .set(PRODUCTS.SLUG, slug)
                            .set(PRODUCTS.TITLE, remoteRecord.title)
                            .set(PRODUCTS.SUBTITLE, remoteRecord.subtitle)
                            .set(PRODUCTS.CREATED, remoteRecord.created)
                            .set(PRODUCTS.CREATED_BY, remoteRecord.createdBy)
                            .set(PRODUCTS.MODIFIED, remoteRecord.modified)
                            .set(PRODUCTS.MODIFIED_BY, remoteRecord.modifiedBy)
                            .set(PRODUCTS.FILENAME, remoteRecord.filename)
                            .set(PRODUCTS.LISTING_IMAGE, remoteRecord.listingImage)
                            .set(PRODUCTS.IMAGE, remoteRecord.image)
                            .set(PRODUCTS.CONFIRMATION_MAILING_GROUP_ID, remoteRecord.confirmationMailingGroupId)
                            .set(PRODUCTS.MAILING_GROUP_ID, remoteRecord.mailingGroupId)
                            .set(PRODUCTS.PRICE_REGULAR, remoteRecord.priceRegular)
                            .set(PRODUCTS.PRICE_DISCOUNTED, remoteRecord.priceDiscounted)
                            .set(PRODUCTS.SIMPLE_SHOP_PRODUCT_ID, remoteRecord.simpleShopProductId)
                            .set(PRODUCTS.AVAILABLE_FOR_SALE, remoteRecord.availableForSale)
                            .set(PRODUCTS.RETURN_PERIOD_DAYS, remoteRecord.returnPeriodDays)
                            .set(PRODUCTS.WAITLIST_MAILING_GROUP_ID, remoteRecord.waitlistMailingGroupId)
                            .execute()
                        productsCreated++
                        logger.debug("Created product: $slug - ${remoteRecord.title}")
                    } else {
                        // Update existing local product (keep local ID, update with remote data)
                        localDsl
                            .update(PRODUCTS)
                            .set(PRODUCTS.CREATED, remoteRecord.created)
                            .set(PRODUCTS.CREATED_BY, remoteRecord.createdBy)
                            .set(PRODUCTS.MODIFIED, remoteRecord.modified)
                            .set(PRODUCTS.MODIFIED_BY, remoteRecord.modifiedBy)
                            .set(PRODUCTS.SLUG, remoteRecord.slug)
                            .set(PRODUCTS.TITLE, remoteRecord.title)
                            .set(PRODUCTS.SUBTITLE, remoteRecord.subtitle)
                            .set(PRODUCTS.FILENAME, remoteRecord.filename)
                            .set(PRODUCTS.LISTING_IMAGE, remoteRecord.listingImage)
                            .set(PRODUCTS.IMAGE, remoteRecord.image)
                            .set(PRODUCTS.CONFIRMATION_MAILING_GROUP_ID, remoteRecord.confirmationMailingGroupId)
                            .set(PRODUCTS.MAILING_GROUP_ID, remoteRecord.mailingGroupId)
                            .set(PRODUCTS.PRICE_REGULAR, remoteRecord.priceRegular)
                            .set(PRODUCTS.PRICE_DISCOUNTED, remoteRecord.priceDiscounted)
                            .set(PRODUCTS.SIMPLE_SHOP_PRODUCT_ID, remoteRecord.simpleShopProductId)
                            .set(PRODUCTS.AVAILABLE_FOR_SALE, remoteRecord.availableForSale)
                            .set(PRODUCTS.RETURN_PERIOD_DAYS, remoteRecord.returnPeriodDays)
                            .set(PRODUCTS.WAITLIST_MAILING_GROUP_ID, remoteRecord.waitlistMailingGroupId)
                            .where(PRODUCTS.ID.eq(existingLocalProduct.id))
                            .execute()

                        productsUpdated++
                        logger.debug("Updated product: $slug - ${remoteRecord.title}")
                    }
                }

                // Sync localizations
                logger.info("Syncing localizations from remote database")
                val remoteLocalisations = remoteDsl.selectFrom(LOCALISATION).fetch()

                remoteLocalisations.forEach { remoteRecord ->
                    val entryKey = remoteRecord.entryKey ?: return@forEach
                    val entryValue = remoteRecord.entryValue ?: ""

                    val existingLocalisation = localisationRepository.findByKey(entryKey)

                    val localisation = Localisation(entryKey, entryValue)

                    if (existingLocalisation == null) {
                        localisationRepository.create(localisation)
                        localisationsCreated++
                        logger.debug("Created localisation: $entryKey")
                    } else {
                        localisationRepository.update(entryKey, localisation)
                        localisationsUpdated++
                        logger.debug("Updated localisation: $entryKey")
                    }
                }

                // Reload localisations cache
                localisationRepository.reloadEntries()

                // Sync articles
                logger.info("Syncing articles from remote database")
                val remoteArticles = remoteDsl.selectFrom(ARTICLES).fetch()
                val syncedArticleIds = mutableListOf<String>()

                remoteArticles.forEach { remoteRecord ->
                    val slug = remoteRecord.slug ?: return@forEach

                    // Find existing local article by slug (not by ID)
                    val existingLocalArticle = localDsl
                        .selectFrom(ARTICLES)
                        .where(ARTICLES.SLUG.eq(slug))
                        .fetchOne()

                    val localArticleId: String
                    if (existingLocalArticle == null) {
                        // Create new article with remote data (including remote ID)
                        localDsl
                            .insertInto(ARTICLES)
                            .set(ARTICLES.ID, remoteRecord.id)
                            .set(ARTICLES.SLUG, slug)
                            .set(ARTICLES.TITLE, remoteRecord.title)
                            .set(ARTICLES.EXTERNAL_ID, remoteRecord.externalId)
                            .set(ARTICLES.VALID_FROM, remoteRecord.validFrom)
                            .set(ARTICLES.VALID_TO, remoteRecord.validTo)
                            .set(ARTICLES.CREATED, remoteRecord.created)
                            .set(ARTICLES.CREATED_BY, remoteRecord.createdBy)
                            .set(ARTICLES.MODIFIED, remoteRecord.modified)
                            .set(ARTICLES.MODIFIED_BY, remoteRecord.modifiedBy)
                            .set(ARTICLES.IMAGE, remoteRecord.image)
                            .set(ARTICLES.PEREX, remoteRecord.perex)
                            .set(ARTICLES.BODY, remoteRecord.body)
                            .set(ARTICLES.BODY_EDITED, remoteRecord.bodyEdited)
                            .set(ARTICLES.EDITOR, remoteRecord.editor)
                            .set(ARTICLES.KEYWORDS, remoteRecord.keywords)
                            .set(ARTICLES.SHOW_ON_BLOG, remoteRecord.showOnBlog)
                            .execute()
                        localArticleId = remoteRecord.id!!
                        articlesCreated++
                        logger.debug("Created article: $slug (ID: $localArticleId) - ${remoteRecord.title}")
                    } else {
                        // Update existing local article (keep local ID, update with remote data)
                        localArticleId = existingLocalArticle.id!!
                        articleUpdateService.replaceText(localArticleId, remoteRecord.bodyEdited.orEmpty(), userId) {
                            localDsl
                                .update(ARTICLES)
                                .set(ARTICLES.EXTERNAL_ID, remoteRecord.externalId)
                                .set(ARTICLES.VALID_FROM, remoteRecord.validFrom)
                                .set(ARTICLES.VALID_TO, remoteRecord.validTo)
                                .set(ARTICLES.CREATED, remoteRecord.created)
                                .set(ARTICLES.CREATED_BY, remoteRecord.createdBy)
                                .set(ARTICLES.MODIFIED, remoteRecord.modified)
                                .set(ARTICLES.MODIFIED_BY, remoteRecord.modifiedBy)
                                .set(ARTICLES.SLUG, remoteRecord.slug)
                                .set(ARTICLES.TITLE, remoteRecord.title)
                                .set(ARTICLES.IMAGE, remoteRecord.image)
                                .set(ARTICLES.PEREX, remoteRecord.perex)
                                .set(ARTICLES.BODY, remoteRecord.body)
                                .set(ARTICLES.BODY_EDITED, remoteRecord.bodyEdited)
                                .set(ARTICLES.EDITOR, remoteRecord.editor)
                                .set(ARTICLES.KEYWORDS, remoteRecord.keywords)
                                .set(ARTICLES.SHOW_ON_BLOG, remoteRecord.showOnBlog)
                                .where(ARTICLES.ID.eq(localArticleId))
                                .execute()
                        }
                        articlesUpdated++
                        logger.debug("Updated article: $slug (local ID: $localArticleId) - ${remoteRecord.title}")
                    }

                    syncedArticleIds.add(localArticleId)

                    // Sync article categories (using local article ID and mapped local category IDs)
                    val remoteCategoryIds = remoteDsl
                        .select(ARTICLE_CATEGORY.CATEGORY_ID)
                        .from(ARTICLE_CATEGORY)
                        .where(ARTICLE_CATEGORY.ARTICLE_ID.eq(remoteRecord.id))
                        .fetch()
                        .map { it.value1() }
                        .filterNotNull()

                    // Map remote category IDs to local category IDs
                    val localCategoryIds = remoteCategoryIds.mapNotNull { remoteCategoryId ->
                        remoteCategoryIdToLocalId[remoteCategoryId].also { localId ->
                            if (localId == null) {
                                logger.warn("No local category mapping found for remote category ID: $remoteCategoryId (article: $slug)")
                            }
                        }
                    }

                    articleCategoryRepository.updateArticleCategories(localArticleId, localCategoryIds)
                }

                // Remove external IDs from all synced articles to prevent accidental Google Docs updates
                if (syncedArticleIds.isNotEmpty()) {
                    logger.info("Removing external IDs from ${syncedArticleIds.size} synced articles")
                    localDsl
                        .update(ARTICLES)
                        .setNull(ARTICLES.EXTERNAL_ID)
                        .where(ARTICLES.ID.`in`(syncedArticleIds))
                        .execute()
                }

                // Sync media
                logger.info("Syncing media from remote database")
                val remoteMedia = remoteDsl.selectFrom(MEDIA).fetch()

                remoteMedia.forEach { remoteRecord ->
                    val filename = remoteRecord.filename ?: return@forEach
                    val contentType = remoteRecord.contentType
                    val size = remoteRecord.size

                    // Check if media exists with the same filename, content_type, and size
                    val existingMedia = localDsl
                        .selectFrom(MEDIA)
                        .where(
                            MEDIA.FILENAME
                                .eq(filename)
                                .and(MEDIA.CONTENT_TYPE.eq(contentType))
                                .and(MEDIA.SIZE.eq(size))
                        ).fetchOne()

                    if (existingMedia == null) {
                        // Create new media record
                        localDsl
                            .insertInto(MEDIA)
                            .set(MEDIA.ID, remoteRecord.id)
                            .set(MEDIA.FILENAME, filename)
                            .set(MEDIA.CONTENT_TYPE, contentType)
                            .set(MEDIA.SIZE, size)
                            .set(MEDIA.DATA, remoteRecord.data)
                            .set(MEDIA.PRIVATE_ACCESS, remoteRecord.privateAccess)
                            .set(MEDIA.WIDTH, remoteRecord.width)
                            .set(MEDIA.HEIGHT, remoteRecord.height)
                            .execute()
                        mediaCreated++
                        logger.debug("Created media: $filename (${contentType ?: "unknown"}, $size bytes)")
                    } else {
                        // Update existing media record (keep the existing id)
                        localDsl
                            .update(MEDIA)
                            .set(MEDIA.DATA, remoteRecord.data)
                            .set(MEDIA.PRIVATE_ACCESS, remoteRecord.privateAccess)
                            .set(MEDIA.WIDTH, remoteRecord.width)
                            .set(MEDIA.HEIGHT, remoteRecord.height)
                            .where(MEDIA.ID.eq(existingMedia.id))
                            .execute()
                        mediaUpdated++
                        logger.debug("Updated media: $filename (${contentType ?: "unknown"}, $size bytes)")
                    }
                }
            }

            val result = SyncResult(
                success = true,
                categoriesCreated = categoriesCreated,
                categoriesUpdated = categoriesUpdated,
                productsCreated = productsCreated,
                productsUpdated = productsUpdated,
                articlesCreated = articlesCreated,
                articlesUpdated = articlesUpdated,
                localisationsCreated = localisationsCreated,
                localisationsUpdated = localisationsUpdated,
                mediaCreated = mediaCreated,
                mediaUpdated = mediaUpdated,
                errorMessage = null
            )

            logger.info("Sync completed successfully: $result")
            return result

        } catch (ex: Exception) {
            logger.error("Error syncing from remote database", ex)
            systemEventLogService.logError(
                ctx = null,
                eventType = SystemEventType.REMOTE_DB_SYNC_FAILED,
                message = "Remote DB sync failed",
                throwable = ex,
                entityType = "JOB",
                entityId = "RemoteDatabaseSyncService.syncFromRemoteDatabase",
                details =
                    "categoriesCreated=$categoriesCreated,categoriesUpdated=$categoriesUpdated," +
                        "productsCreated=$productsCreated,productsUpdated=$productsUpdated," +
                        "articlesCreated=$articlesCreated,articlesUpdated=$articlesUpdated," +
                        "localisationsCreated=$localisationsCreated,localisationsUpdated=$localisationsUpdated," +
                        "mediaCreated=$mediaCreated,mediaUpdated=$mediaUpdated"
            )
            return SyncResult(
                success = false,
                categoriesCreated = categoriesCreated,
                categoriesUpdated = categoriesUpdated,
                productsCreated = productsCreated,
                productsUpdated = productsUpdated,
                articlesCreated = articlesCreated,
                articlesUpdated = articlesUpdated,
                localisationsCreated = localisationsCreated,
                localisationsUpdated = localisationsUpdated,
                mediaCreated = mediaCreated,
                mediaUpdated = mediaUpdated,
                errorMessage = ex.message ?: "Unknown error occurred"
            )
        }
    }

    data class SyncResult(
        val success: Boolean,
        val categoriesCreated: Int,
        val categoriesUpdated: Int,
        val productsCreated: Int,
        val productsUpdated: Int,
        val articlesCreated: Int,
        val articlesUpdated: Int,
        val localisationsCreated: Int,
        val localisationsUpdated: Int,
        val mediaCreated: Int,
        val mediaUpdated: Int,
        val errorMessage: String?
    )
}
