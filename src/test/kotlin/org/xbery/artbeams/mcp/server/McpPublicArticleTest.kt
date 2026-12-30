package org.xbery.artbeams.mcp.server

import io.kotest.assertions.withClue
import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.verify
import org.xbery.artbeams.articles.ArticleTestServices
import org.xbery.artbeams.blocks.domain.BlockProblem
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.jooq.schema.tables.references.ARTICLES
import org.xbery.artbeams.jooq.schema.tables.references.USER_ACTIVITY_LOG
import org.xbery.artbeams.mcp.AgentTokens
import org.xbery.artbeams.mcp.McpTestServer
import org.xbery.artbeams.mcp.ToolAnswer
import java.time.Duration

/** What an agent can change in an article that visitors already see. */
@EnabledIf(DockerCondition::class)
class McpPublicArticleTest :
    StringSpec({
        lateinit var server: McpTestServer
        lateinit var admin: AgentTokens
        beforeSpec {
            server = McpTestServer(
                "mcp.limits.changes-per-minute" to "1000",
                "mcp.limits.changes-per-hour" to "1000",
                "mcp.limits.calls-per-minute" to "1000"
            )
        }
        afterSpec { server.close() }
        beforeTest {
            server.reset()
            clearMocks(server.articles.googleDocsService)
            admin = server.connect("admin")
        }

        fun read(id: String) = server.callTool(admin.access, "article_get", "id" to id).data.path("data")

        fun update(id: String, vararg arguments: Pair<String, Any?>): ToolAnswer =
            server.callTool(admin.access, "article_update", "id" to id, "expected_modified" to read(id).path("modified").stringValue(), *arguments)

        fun ToolAnswer.error(): String = data.path("error").stringValue()

        fun stored(id: String) = server.articles.articleRepository.requireById(id)

        fun agentRecords() = server.database.dsl
            .selectFrom(USER_ACTIVITY_LOG)
            .where(USER_ACTIVITY_LOG.IMPERSONATOR.isNotNull)
            .fetch()

        fun pairWithGoogleDoc(id: String, text: String) {
            server.database.dsl
                .update(ARTICLES)
                .set(ARTICLES.EXTERNAL_ID, "google-doc")
                .where(ARTICLES.ID.eq(id))
                .execute()
            every { server.articles.googleDocsService.readGoogleDoc("google-doc") } returns text
        }

        "a text of a public article changed by an agent is public, recorded, and the former text can be restored" {
            val id = server.articles.createArticle("Text of the user")
            val answer = update(id, "body" to "Text of the **agent**", "title" to "New title", "perex" to "New perex", "keywords" to "a, b")
            answer.isError shouldBe false
            answer.data.path("draft").booleanValue() shouldBe false

            val public = requireNotNull(server.articles.articleRepository.findBySlugPublic("sales-page"))
            public.body shouldContain "Text of the <strong>agent</strong>"
            listOf(public.title, public.perex, public.keywords) shouldBe listOf("New title", "New perex", "a, b")
            val record = agentRecords().single()
            listOf(record.impersonator, record.userId, record.actionType, record.entityId) shouldBe listOf("agent", "admin", "CONTENT_UPDATED", id)

            val version = server.articles.versions(id).single()
            version.bodyEdited shouldBe "Text of the user"
            version.info.replacedBy shouldBe "admin"
            server.articles.articleService.restoreArticleText(id, version.info.id, ArticleTestServices.ctx("admin"))
            server.articles.currentText(id) shouldBe "Text of the user"
            stored(id).draft shouldBe false
        }

        "each text of a public article replaced by an agent is in the history, also a new one" {
            val id = server.articles.createArticle("Text of the user")
            update(id, "body" to "First text of the agent").isError shouldBe false
            server.articles.clock.now = server.articles.clock.now
                .plus(Duration.ofMinutes(1))
            update(id, "body" to "Second text of the agent").isError shouldBe false
            server.articles.archivedTexts(id) shouldContainExactly listOf("Text of the user", "First text of the agent")
        }

        "an agent cannot change where, when and to whom a public article is shown" {
            val id = server.articles.createArticle("Text")
            val before = stored(id)
            mapOf(
                "slug" to "other",
                "valid_from" to "2020-01-01T00:00:00Z",
                "valid_to" to "2020-01-01T00:00:00Z",
                "show_on_blog" to false,
                "course_id" to "course",
                "module_id" to "module"
            ).forEach { (name, value) ->
                withClue(name) {
                    update(id, name to value, "body" to "Text of the agent").error() shouldContain
                        "The article is public, agents cannot change: $name"
                }
            }
            update(id, "draft" to true).error() shouldContain "draft is not known"
            stored(id) shouldBe before
            agentRecords().shouldBeEmpty()

            val current = read(id)
            update(
                id,
                "slug" to "sales-page",
                "valid_from" to current.path("valid_from").stringValue(),
                "valid_to" to null,
                "show_on_blog" to current.path("show_on_blog").booleanValue(),
                "body" to "Text of the agent"
            ).isError shouldBe false
            stored(id).validity shouldBe before.validity
        }

        "a redactor cannot change a public article through an agent" {
            val id = server.articles.createArticle("Public text")
            val redactor = server.connect("redactor")
            val modified = read(id).path("modified").stringValue()
            val answer = server.callTool(
                redactor.access,
                "article_update",
                "id" to id,
                "expected_modified" to modified,
                "body" to "Text of the agent"
            )
            answer.isError shouldBe true
            answer.error() shouldContain "only with drafts"
            server.articles.currentText(id) shouldBe "Public text"
            agentRecords().shouldBeEmpty()
        }

        "active content is refused in a public article in all formats and nothing is changed" {
            val id = server.articles.createArticle("Public text")
            val before = stored(id)
            listOf("markdown", "html").forEach { editor ->
                listOf(
                    "x <script>alert(1)</script>",
                    "<img src=x onerror=alert(1)>",
                    "<svg onload=alert(1)>",
                    "<a href=\"java&#10;script:alert(1)\">x</a>",
                    "<iframe src=\"https://evil.example.com\"></iframe>",
                    "<form action=\"/admin/users\"><button>x</button></form>",
                    "<span data-i18n-key=\"cookies.info\">x</span>",
                    "<!-- the rest of the page"
                ).forEach { body ->
                    withClue("$editor $body") { update(id, "editor" to editor, "body" to body).error() shouldContain "active content" }
                }
            }
            update(id, "body" to "[x](JavaScript:alert(1))").error() shouldContain "active content"
            update(id, "body" to "text {onclick=\"alert(1)\"}").error() shouldContain "active content"
            update(id, "body" to ">".repeat(20_000) + " x").error() shouldContain "nested too deep"
            update(id, "body" to "x".repeat(200_001)).isError shouldBe true
            stored(id) shouldBe before
            server.articles.archivedTexts(id).shouldBeEmpty()
            agentRecords().shouldBeEmpty()
        }

        "mistakes in blocks of a public article are returned and nothing is changed" {
            val id = server.articles.createArticle("Public text")
            every { server.articles.articleBlocksService.findErrors(any()) } returns listOf(BlockProblem.error(1, "Unknown block \"x\""))
            try {
                val answer = update(id, "editor" to "blocks", "body" to "::: x\n:::")
                answer.data
                    .path("problems")
                    .path(0)
                    .path("line")
                    .intValue() shouldBe 1
                server.articles.currentText(id) shouldBe "Public text"
            } finally {
                every { server.articles.articleBlocksService.findErrors(any()) } returns emptyList()
            }
        }

        "a newer text of the paired document is not published by a change of an agent" {
            val id = server.articles.createArticle("Public text")
            pairWithGoogleDoc(id, "Newer text <script>alert(1)</script>")
            update(id, "title" to "New title").error() shouldContain "paired external document has another text"
            stored(id).title shouldBe "Sales page"
            server.articles.currentText(id) shouldBe "Public text"
            verify(exactly = 0) { server.articles.googleDocsService.updateArticleWithGoogleDoc(any(), any()) }
            verify(exactly = 0) { server.articles.googleDocsService.writeGoogleDoc(any(), any()) }
            agentRecords().shouldBeEmpty()

            update(id, "disconnect_external_document" to true, "title" to "New title").isError shouldBe false
            stored(id).externalId shouldBe null
            server.articles.currentText(id) shouldBe "Public text"
        }

        "a public article with the same text in the paired document can be changed" {
            val id = server.articles.createArticle("Public text")
            pairWithGoogleDoc(id, "Public text\n")
            update(id, "body" to "Text of the agent").isError shouldBe false
            server.articles.currentText(id) shouldBe "Text of the agent"
            verify(exactly = 1) { server.articles.googleDocsService.writeGoogleDoc("google-doc", "Text of the agent") }
        }
    })
