package org.xbery.artbeams.articles.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import org.xbery.artbeams.articles.ArticleTestServices
import org.xbery.artbeams.articles.ArticleTestServices.Companion.ctx
import org.xbery.artbeams.articles.domain.ArticleSavedEvent
import org.xbery.artbeams.articles.repository.ArticleCategoryRepository
import org.xbery.artbeams.common.error.NotFoundException
import org.xbery.artbeams.common.markdown.MarkdownConverter
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.evernote.domain.Note
import org.xbery.artbeams.google.docs.GoogleDocsService
import org.xbery.artbeams.jooq.schema.tables.references.ARTICLES
import org.xbery.artbeams.sync.service.RemoteDatabaseSyncService
import java.io.File
import java.time.Instant
import kotlin.concurrent.thread

/** Archive of article texts with the real database and services. */
@EnabledIf(DockerCondition::class)
class ArticleTextArchiveTest :
    StringSpec({
        lateinit var database: TestDatabase
        lateinit var services: ArticleTestServices

        beforeSpec {
            database = TestDatabase()
            services = ArticleTestServices(database)
        }
        afterSpec { database.close() }
        beforeTest {
            services.reset()
            clearMocks(services.appConfig, services.searchIndexer, services.eventPublisher)
            every { services.appConfig.findConfig(any()) } returns null
        }

        fun setExternalId(id: String, externalId: String) {
            database.dsl
                .update(ARTICLES)
                .set(ARTICLES.EXTERNAL_ID, externalId)
                .where(ARTICLES.ID.eq(id))
                .execute()
        }

        "only a text older than one day is archived" {
            val id = services.createArticle("T0")

            services.saveText(id, "T1", "2026-12-10T10:00:00Z", "admin")
            services.archivedTexts(id).shouldContainExactly("T0")

            services.saveText(id, "T2", "2026-12-10T10:05:00Z")
            services.archivedTexts(id).shouldContainExactly("T0")

            services.saveText(id, "T3", "2026-12-12T09:00:00Z")
            services.archivedTexts(id).shouldContainExactly("T0", "T2")
            services.currentText(id) shouldBe "T3"

            val (first, second) = services.versions(id).map { it.info }
            first.validFrom shouldBe Instant.parse("2026-12-01T10:00:00Z")
            first.validTo shouldBe Instant.parse("2026-12-10T10:00:00Z")
            first.authorId shouldBe "editor"
            first.replacedBy shouldBe "admin"
            first.editor shouldBe "markdown"
            second.validFrom shouldBe Instant.parse("2026-12-10T10:05:00Z")
        }

        "text exactly one day old is archived, a newer one is not" {
            val id = services.createArticle("T0")
            services.saveText(id, "T1", "2026-12-02T09:59:59Z")
            services.archivedTexts(id).shouldBeEmpty()

            services.saveText(id, "T2", "2026-12-03T09:59:59Z")
            services.archivedTexts(id).shouldContainExactly("T1")
        }

        "save without a change of the text neither archives it nor makes it look new" {
            val id = services.createArticle("First line\nsecond line\n")
            services.clock.now = Instant.parse("2026-12-10T10:00:00Z")
            val edited = services.edited(id)
            // The browser sends CRLF and the form trims the text.
            services.articleService.saveArticle(
                edited.copy(title = "New title", draft = true, bodyEdited = "First line\r\nsecond line"),
                ctx("admin")
            )
            services.archivedTexts(id).shouldBeEmpty()

            services.saveText(id, "T1", "2026-12-10T10:01:00Z")

            services.archivedTexts(id).size shouldBe 1
            services
                .versions(id)
                .single()
                .info.validFrom shouldBe Instant.parse("2026-12-01T10:00:00Z")
        }

        "text of unknown age is archived" {
            val id = services.createArticle("T0")
            database.dsl
                .update(ARTICLES)
                .setNull(ARTICLES.BODY_EDITED_TIME)
                .setNull(ARTICLES.BODY_EDITED_BY)
                .execute()

            services.saveText(id, "T1", "2026-12-01T10:01:00Z")

            val version = services.versions(id).single()
            version.bodyEdited shouldBe "T0"
            version.info.validFrom shouldBe null
            version.info.authorId shouldBe null
        }

        "empty text is not archived" {
            val id = services.createArticle(" ")
            services.saveText(id, "T1", "2026-12-10T10:00:00Z")
            services.archivedTexts(id).shouldBeEmpty()
        }

        "interval is configurable, an invalid value means the default" {
            val id = services.createArticle("T0")
            every { services.appConfig.findConfig(ArticleUpdateService.MIN_TEXT_AGE_CONFIG_KEY) } returns "1h"
            services.saveText(id, "T1", "2026-12-01T11:00:00Z")
            services.archivedTexts(id).shouldContainExactly("T0")

            listOf("a day", "-1d").forEachIndexed { i, invalid ->
                every { services.appConfig.findConfig(ArticleUpdateService.MIN_TEXT_AGE_CONFIG_KEY) } returns invalid
                services.saveText(id, "invalid $i", "2026-12-01T2$i:00:00Z")
            }
            services.archivedTexts(id).shouldContainExactly("T0")
        }

        "text is not archived when the update fails" {
            val id = services.createArticle("T0")
            services.clock.now = Instant.parse("2026-12-10T10:00:00Z")

            shouldThrowAny { services.articleService.saveArticle(services.edited(id).copy(slug = "s".repeat(200), bodyEdited = "T1"), ctx("editor")) }

            services.archivedTexts(id).shouldBeEmpty()
            services.currentText(id) shouldBe "T0"
        }

        "restore archives also a new text and regenerates everything derived from the text" {
            val id = services.createArticle("**T0**")
            services.saveText(id, "T1", "2026-12-10T10:00:00Z")
            services.clock.now = Instant.parse("2026-12-10T10:05:00Z")
            // Format of the editor was changed too
            services.articleService.saveArticle(services.edited(id).copy(bodyEdited = "<p>T2</p>", editor = "html"), ctx("editor"))
            val version = services.versions(id).single()
            clearMocks(services.searchIndexer, services.eventPublisher)

            services.clock.now = Instant.parse("2026-12-10T10:06:00Z")
            services.articleService.restoreArticleText(id, version.info.id, ctx("admin"))

            val article = services.articleRepository.requireById(id)
            article.bodyEdited shouldBe "**T0**"
            article.body shouldContain "<strong>T0</strong>"
            article.editor shouldBe "markdown"
            article.title shouldBe "Sales page"
            services.archivedTexts(id).shouldContainExactly("**T0**", "<p>T2</p>")
            services
                .versions(id)
                .last()
                .info.replacedBy shouldBe "admin"
            verify(exactly = 1) { services.searchIndexer.indexArticle(match { it.bodyEdited == "**T0**" }) }
            verify(exactly = 1) { services.eventPublisher.publishEvent(any<ArticleSavedEvent>()) }
        }

        "restore of the current text creates no version and a version of another article is not found" {
            val id = services.createArticle("T0")
            services.saveText(id, "T1", "2026-12-10T10:00:00Z")
            val versionId = services
                .versions(id)
                .single()
                .info.id
            services.clock.now = Instant.parse("2026-12-10T10:05:00Z")
            repeat(2) { services.articleService.restoreArticleText(id, versionId, ctx("admin")) }
            services.archivedTexts(id).shouldContainExactly("T0", "T1")

            val other = services.createArticle("Other", "other")
            shouldThrow<NotFoundException> { services.articleService.restoreArticleText(other, versionId, ctx("admin")) }
            services.currentText(other) shouldBe "Other"
        }

        "versions stay after the article is deleted" {
            val id = services.createArticle("T0")
            services.saveText(id, "T1", "2026-12-10T10:00:00Z")
            services.articleService.deleteArticle(id, ctx("admin"))
            services.archivedTexts(id).shouldContainExactly("T0")
        }

        "import from Evernote archives the replaced text" {
            val id = services.createArticle("T0")
            setExternalId(id, "a-b-c-d-e")
            services.clock.now = Instant.parse("2026-12-10T10:00:00Z")
            every { services.evernoteApi.findNoteWithCleanedContentByGuid("a-b-c-d-e", any()) } returns
                mockk<Note> {
                    every { title } returns "Note"
                    every { body } returns "From Evernote"
                }

            services.articleService.findEditedArticle(id, true, ctx("admin")).bodyEdited shouldBe "From Evernote"

            services.archivedTexts(id).shouldContainExactly("T0")
            services
                .versions(id)
                .single()
                .info.replacedBy shouldBe "admin"
        }

        "import from Google Docs archives the replaced text" {
            val id = services.createArticle("T0")
            setExternalId(id, "google-doc")
            services.clock.now = Instant.parse("2026-12-10T10:00:00Z")
            val googleDocs = spyk(GoogleDocsService(mockk(relaxed = true), MarkdownConverter(), services.updateService))
            every { googleDocs.readGoogleDoc("google-doc") } returns "From Google\n"

            googleDocs.updateArticleWithGoogleDoc(services.articleRepository.requireById(id), "admin")

            services.currentText(id) shouldBe "From Google\n"
            services.archivedTexts(id).shouldContainExactly("T0")
        }

        "text with blocks is never exchanged with an external document" {
            val id = services.createArticle("T0")
            val ctx = ArticleTestServices.ctx("editor")
            clearMocks(services.googleDocsService, answers = false)

            services.articleService.saveArticle(services.edited(id).copy(editor = "blocks", externalId = "google-doc", bodyEdited = "::: text"), ctx)
            services.articleService.findEditedArticle(id, true, ctx).bodyEdited shouldBe "::: text"

            services.articleRepository.requireById(id).body shouldBe "<div class=\"blocks\">::: text</div>"
            verify(exactly = 0) { services.googleDocsService.writeGoogleDoc(any(), any()) }
            verify(exactly = 0) { services.googleDocsService.updateArticleWithGoogleDoc(any(), any()) }
        }

        "restored text with blocks is not paired with Evernote and the import skips it" {
            val id = services.createArticle("T0")
            services.articleService.saveArticle(services.edited(id).copy(editor = "blocks", bodyEdited = "::: text"), ctx("editor"))
            services.clock.now = Instant.parse("2026-12-10T10:00:00Z")
            services.articleService.saveArticle(services.edited(id).copy(editor = "markdown", bodyEdited = "T1"), ctx("editor"))
            setExternalId(id, "a-b-c-d-e")

            services.articleService.restoreArticleText(
                id,
                services
                    .versions(id)
                    .last()
                    .info.id,
                ctx("admin")
            )

            val restored = services.articleRepository.requireById(id)
            restored.editor shouldBe "blocks"
            restored.body shouldBe "<div class=\"blocks\">::: text</div>"
            restored.externalId.orEmpty() shouldBe ""
            services.evernoteImporter.updateArticleWithNote(restored.copy(externalId = "a-b-c-d-e"), "admin") shouldBe null
        }

        "synchronisation from a remote database archives the replaced text" {
            val id = services.createArticle("T0")
            services.clock.now = Instant.parse("2026-12-10T10:00:00Z")
            TestDatabase().use { remote ->
                ArticleTestServices(remote).createArticle("From remote")
                every { services.appConfig.findConfig("remote.db.connection") } returns remote.connectionUrl
                RemoteDatabaseSyncService(
                    services.appConfig,
                    database.dsl,
                    ArticleCategoryRepository(database.dsl),
                    services.updateService,
                    mockk(relaxed = true),
                    mockk(relaxed = true)
                ).syncFromRemoteDatabase("admin")
            }

            services.currentText(id) shouldBe "From remote"
            services.archivedTexts(id).shouldContainExactly("T0")
        }

        "parallel update waits for the first one, so the same text is not archived twice" {
            val id = services.createArticle("T0")
            services.clock.now = Instant.parse("2026-12-10T10:00:00Z")
            val article = services.articleRepository.requireById(id)
            var second: Thread? = null

            services.updateService.replaceText(id, "T1", "admin") {
                second = thread { services.updateService.update(article.copy(bodyEdited = "T2"), "editor") }
                Thread.sleep(500)
                services.articleRepository.update(article.copy(bodyEdited = "T1"))
            }
            second?.join()

            services.currentText(id) shouldBe "T2"
            services.archivedTexts(id).shouldContainExactly("T0")
        }

        "articles are written only by ArticleUpdateService" {
            val writes = Regex("""articleRepository\s*\.(update|create)\w*\(|\.update\(ARTICLES\)|\.insertInto\(ARTICLES\)|ARTICLES\.BODY_EDITED,""")
            val files = File("src/main/kotlin")
                .walk()
                .filter { it.extension == "kt" && writes.containsMatchIn(it.readText()) }
                .map { it.name }
                .toSet()

            // RemoteDatabaseSyncService updates the text inside of ArticleUpdateService.replaceText.
            files shouldBe setOf("ArticleUpdateService.kt", "ArticleRepository.kt", "RemoteDatabaseSyncService.kt")
            File("src/main/kotlin/org/xbery/artbeams/sync/service/RemoteDatabaseSyncService.kt").readText() shouldContain
                "articleUpdateService.replaceText("
        }
    })
