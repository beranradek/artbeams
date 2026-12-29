package org.xbery.artbeams.articles

import io.mockk.every
import io.mockk.mockk
import org.springframework.context.ApplicationEventPublisher
import org.xbery.artbeams.articles.domain.ArchivedArticleText
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.domain.EditedArticle
import org.xbery.artbeams.articles.repository.ArticleArchiveRepository
import org.xbery.artbeams.articles.repository.ArticleCategoryRepository
import org.xbery.artbeams.articles.repository.ArticleRepository
import org.xbery.artbeams.articles.repository.mapper.ArticleMapper
import org.xbery.artbeams.articles.repository.mapper.ArticleUnmapper
import org.xbery.artbeams.articles.service.ArticleBlocksService
import org.xbery.artbeams.articles.service.ArticleHistoryService
import org.xbery.artbeams.articles.service.ArticleServiceImpl
import org.xbery.artbeams.articles.service.ArticleUpdateService
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.context.OperationCtx
import org.xbery.artbeams.common.context.OriginStamp
import org.xbery.artbeams.common.markdown.MarkdownConverter
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.persistence.MutableClock
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.evernote.service.EvernoteApi
import org.xbery.artbeams.evernote.service.EvernoteImporter
import org.xbery.artbeams.google.docs.GoogleDocsService
import org.xbery.artbeams.jooq.schema.tables.references.ARTICLES
import org.xbery.artbeams.jooq.schema.tables.references.ARTICLES_ARCHIVE
import org.xbery.artbeams.search.service.SearchIndexer
import org.xbery.artbeams.users.domain.User
import org.xbery.artbeams.users.repository.UserRepository
import java.time.Instant

/** Real article services over a throwaway database, only external systems and the search index are mocks. */
class ArticleTestServices(
    val database: TestDatabase
) {
    val clock = MutableClock(Instant.parse("2026-12-01T10:00:00Z"))
    val appConfig = mockk<AppConfig> { every { findConfig(any()) } returns null }
    val articleRepository = ArticleRepository(database.dsl, ArticleMapper(), ArticleUnmapper())
    val archiveRepository = ArticleArchiveRepository(database.dsl)
    val updateService = database.transactional(ArticleUpdateService(articleRepository, archiveRepository, appConfig, clock))
    val userRepository = mockk<UserRepository> { every { findLoginsByIds(any()) } returns mapOf("editor" to "jana", "admin" to "radek") }
    val historyService = ArticleHistoryService(archiveRepository, userRepository)
    val evernoteApi = mockk<EvernoteApi>(relaxed = true)
    val evernoteImporter = EvernoteImporter(evernoteApi, articleRepository, updateService, MarkdownConverter())
    val googleDocsService = mockk<GoogleDocsService>(relaxed = true)
    val searchIndexer = mockk<SearchIndexer>(relaxed = true)
    val eventPublisher = mockk<ApplicationEventPublisher>(relaxed = true)
    val articleBlocksService = mockk<ArticleBlocksService> {
        every { toHtml(any(), any()) } answers { "<div class=\"blocks\">${firstArg<String>()}</div>" }
        every { findErrors(any()) } returns emptyList()
    }
    val articleService = ArticleServiceImpl(
        articleRepository,
        updateService,
        historyService,
        ArticleCategoryRepository(database.dsl),
        MarkdownConverter(),
        articleBlocksService,
        evernoteApi,
        evernoteImporter,
        googleDocsService,
        searchIndexer,
        eventPublisher
    )

    fun reset() {
        database.dsl.deleteFrom(ARTICLES).execute()
        database.dsl.deleteFrom(ARTICLES_ARCHIVE).execute()
        clock.now = Instant.parse("2026-12-01T10:00:00Z")
    }

    fun createArticle(text: String, slug: String = "sales-page"): String =
        requireNotNull(articleService.saveArticle(Article.EmptyEdited.copy(slug = slug, title = "Sales page", bodyEdited = text), ctx("editor"))).id

    fun edited(id: String): EditedArticle = articleService.findEditedArticle(id, false, ctx("editor"))

    fun saveText(id: String, text: String, at: String? = null, userId: String = "editor") {
        at?.let { clock.now = Instant.parse(it) }
        articleService.saveArticle(edited(id).copy(bodyEdited = text), ctx(userId))
    }

    fun currentText(id: String): String = edited(id).bodyEdited

    /** Archived versions from the oldest one. */
    fun versions(id: String): List<ArchivedArticleText> = archiveRepository
        .findByArticleId(id, Pagination(0, 100))
        .records
        .reversed()
        .map { requireNotNull(archiveRepository.findVersion(id, it.id)) }

    fun archivedTexts(id: String): List<String> = versions(id).map { it.bodyEdited }

    companion object {
        fun user(id: String) = User(AssetAttributes(id, Instant.EPOCH, "x", Instant.EPOCH, "x"), id, "", "", "", null, emptyList())

        fun ctx(userId: String) = OperationCtx(user(userId), OriginStamp(Instant.EPOCH, "test", userId))
    }
}
