package org.xbery.artbeams.articles.service

import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.Cacheable
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.domain.ArticleSavedEvent
import org.xbery.artbeams.articles.domain.ArticleText
import org.xbery.artbeams.articles.domain.EditedArticle
import org.xbery.artbeams.articles.repository.ArticleCategoryRepository
import org.xbery.artbeams.articles.repository.ArticleRepository
import org.xbery.artbeams.blocks.domain.BLOCKS_EDITOR
import org.xbery.artbeams.categories.service.CategoryServiceImpl
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.context.OperationCtx
import org.xbery.artbeams.common.markdown.MarkdownConverter
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.overview.ResultPage
import org.xbery.artbeams.evernote.service.EvernoteApi
import org.xbery.artbeams.evernote.service.EvernoteImporter
import org.xbery.artbeams.google.docs.GoogleDocsService
import org.xbery.artbeams.search.service.SearchIndexer

/**
 * @author Radek Beran
 */
@Service
class ArticleServiceImpl(
    private val articleRepository: ArticleRepository,
    private val articleUpdateService: ArticleUpdateService,
    private val articleHistoryService: ArticleHistoryService,
    private val articleCategoryRepository: ArticleCategoryRepository,
    private val markdownConverter: MarkdownConverter,
    private val articleBlocksService: ArticleBlocksService,
    private val evernoteApi: EvernoteApi,
    private val evernoteImporter: EvernoteImporter,
    private val googleDocsService: GoogleDocsService,
    private val searchIndexer: SearchIndexer,
    private val eventPublisher: ApplicationEventPublisher
) : ArticleService {
    protected val logger: Logger = LoggerFactory.getLogger(this::class.java)

    override fun findArticles(pagination: Pagination): ResultPage<Article> {
        logger.trace("Finding articles")
        return articleRepository.findArticles(pagination)
    }

    override fun findDraftArticles(pagination: Pagination): ResultPage<Article> {
        logger.trace("Finding draft articles")
        return articleRepository.findDraftArticles(pagination)
    }

    @CacheEvict(value = [Article.CACHE_NAME, CategoryServiceImpl.ARTICLE_CATEGORIES_CACHE_NAME], allEntries = true)
    override fun saveArticle(
        edited: EditedArticle,
        ctx: OperationCtx,
        alwaysArchiveText: Boolean
    ): Article? = storeArticle(edited, ctx, alwaysArchiveText)

    @CacheEvict(value = [Article.CACHE_NAME, CategoryServiceImpl.ARTICLE_CATEGORIES_CACHE_NAME], allEntries = true)
    override fun restoreArticleText(articleId: String, versionId: String, ctx: OperationCtx): Article? {
        logger.info("Restoring version $versionId of the text of article $articleId")
        val version = articleHistoryService.requireVersion(articleId, versionId)
        val edited = articleRepository.requireById(articleId).toEdited(findArticleCategories(articleId))
        // Reason: a text written in another format would be rendered incorrectly.
        val editor = version.info.editor ?: edited.editor
        val restored = edited.copy(
            bodyEdited = version.bodyEdited,
            editor = editor,
            // Reason: a text with blocks cannot be paired with an external document.
            externalId = if (editor == BLOCKS_EDITOR) null else edited.externalId
        )
        return storeArticle(restored, ctx, alwaysArchiveText = true)
    }

    private fun storeArticle(
        edited: EditedArticle,
        ctx: OperationCtx,
        alwaysArchiveText: Boolean
    ): Article? =
        try {
            val userId = userId(ctx)
            val htmlBody = toHtml(edited)
            val updatedArticle =
                if (edited.id == AssetAttributes.EMPTY_ID) {
                    articleUpdateService.create(Article.Empty.updatedWith(edited, htmlBody, userId), userId)
                } else {
                    val article = articleRepository.requireById(edited.id)
                    articleUpdateService.update(article.updatedWith(edited, htmlBody, userId), userId, alwaysArchiveText)
                }
            articleCategoryRepository.updateArticleCategories(updatedArticle.id, edited.categories)

            // Reason: before the external document, its failure must not leave old data in the search index and cache.
            searchIndexer.indexArticle(updatedArticle)
            eventPublisher.publishEvent(ArticleSavedEvent(updatedArticle))

            // Update article's markdown in Evernote, or Google Document
            updatedArticle.externalId?.let { externalId ->
                // Reason: an external document has no blocks, it would replace the text with an ordinary one.
                if (externalId != "" && updatedArticle.editor != BLOCKS_EDITOR) {
                    if (updatedArticle.bodyEdited.trim() != "") {
                        // External id is set and also some content that can be synced was created
                        // (so we do not replace the remote content accidentally with nothing!)
                        if (evernoteImporter.isEvernoteIdentifier(externalId)) {
                            evernoteApi.updateNote(externalId, updatedArticle.bodyEdited)
                        } else {
                            googleDocsService.writeGoogleDoc(externalId, updatedArticle.bodyEdited)
                        }
                    }
                }
            }

            updatedArticle
        } catch (ex: Exception) {
            logger.error("Update of article ${edited.id} finished with error ${ex.message}", ex)
            throw ex
        }

    override fun findEditedArticle(
        id: String,
        updateWithExternalData: Boolean,
        ctx: OperationCtx
    ): EditedArticle {
        val article = articleRepository.requireById(id)
        val articleUpdatedWithExternalData =
            if (article.externalId != null && updateWithExternalData && article.editor != BLOCKS_EDITOR) {
                if (evernoteImporter.isEvernoteIdentifier(article.externalId)) {
                    // Evernote note identifier
                    evernoteImporter.updateArticleWithNote(article, userId(ctx)) ?: article
                } else {
                    // Google doc identifier
                    googleDocsService.updateArticleWithGoogleDoc(article, userId(ctx)) ?: article
                }
            } else {
                article
            }
        val categoryIds = findArticleCategories(articleUpdatedWithExternalData.id)
        return articleUpdatedWithExternalData.toEdited(categoryIds)
    }

    override fun hasOtherExternalText(article: Article): Boolean {
        val externalId = article.externalId
        if (externalId.isNullOrBlank() || article.editor == BLOCKS_EDITOR) return false
        val text = if (evernoteImporter.isEvernoteIdentifier(externalId)) {
            evernoteApi.findNoteWithCleanedContentByGuid(externalId, evernoteApi.getEvernoteStoreClient())?.body
        } else {
            googleDocsService.readGoogleDoc(externalId)
        }
        return !text.isNullOrBlank() && ArticleText.normalize(text) != ArticleText.normalize(article.bodyEdited)
    }

    @Cacheable(Article.CACHE_NAME)
    override fun findBySlug(slug: String): Article? {
        logger.trace("Finding article by slug $slug")
        return articleRepository.findBySlug(slug)
    }

    // Reason: findBySlug returns also drafts and uses the same cache, the key must be different
    @Cacheable(Article.CACHE_NAME, key = "'public:' + #slug")
    override fun findBySlugPublic(slug: String): Article? {
        logger.trace("Finding public article by slug $slug")
        return articleRepository.findBySlugPublic(slug)
    }

    @Cacheable(Article.CACHE_NAME)
    override fun findLatest(limit: Int): List<Article> {
        logger.trace("Finding latest $limit articles")
        return articleRepository.findLatest(limit)
    }

    override fun findByCategoryId(
        categoryId: String,
        limit: Int
    ): List<Article> = articleRepository.findByCategoryId(categoryId, limit)

    override fun findByQuery(
        query: String,
        limit: Int
    ): List<Article> = articleRepository.findByQuery(query, limit)

    @CacheEvict(value = [Article.CACHE_NAME], allEntries = true)
    override fun deleteArticle(id: String, ctx: OperationCtx): Boolean {
        logger.info("Deleting article $id")
        // Remove category bindings first
        articleCategoryRepository.updateArticleCategories(id, emptyList())
        // Remove from search index
        searchIndexer.deleteArticle(id)
        return articleRepository.deleteById(id)
    }

    private fun toHtml(edited: EditedArticle): String = when (edited.editor) {
        "html" -> edited.bodyEdited
        BLOCKS_EDITOR -> articleBlocksService.toHtml(edited.bodyEdited, edited.slug)
        else -> markdownConverter.markdownToHtml(edited.bodyEdited)
    }

    private fun userId(ctx: OperationCtx): String = ctx.loggedUser?.id ?: AssetAttributes.EMPTY_ID

    private fun findArticleCategories(articleId: String): List<String> =
        articleCategoryRepository.findArticleCategoryIdsByArticleId(articleId)
}
