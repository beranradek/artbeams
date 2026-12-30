package org.xbery.artbeams.mcp.server

import io.kotest.assertions.withClue
import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.verify
import org.springframework.http.HttpHeaders
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.xbery.artbeams.articles.ArticleTestServices
import org.xbery.artbeams.blocks.domain.BlockProblem
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.jooq.schema.tables.references.ARTICLES
import org.xbery.artbeams.jooq.schema.tables.references.USER_ACTIVITY_LOG
import org.xbery.artbeams.localisation.domain.Localisation
import org.xbery.artbeams.localisation.service.LocalisationService
import org.xbery.artbeams.mcp.AgentTokens
import org.xbery.artbeams.mcp.McpTestServer
import org.xbery.artbeams.mcp.ToolAnswer
import org.xbery.artbeams.mcp.access.service.AgentAccessService
import org.xbery.artbeams.media.repository.MediaRepository
import java.time.Duration
import java.util.Base64

/** Calls of tools through HTTP with real article services, history, audit and database. */
@EnabledIf(DockerCondition::class)
class McpToolCallTest :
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
            admin = server.connect("admin")
        }

        fun create(vararg arguments: Pair<String, Any?>): ToolAnswer =
            server.callTool(
                admin.access,
                "article_create",
                *arrayOf<Pair<String, Any?>>("title" to "Příliš žluťoučký", "slug" to "clanek"),
                *arguments
            )

        fun update(id: String, vararg arguments: Pair<String, Any?>): ToolAnswer {
            val modified = server
                .callTool(admin.access, "article_get", "id" to id)
                .data
                .path("data")
                .path("modified")
                .stringValue()
            return server.callTool(admin.access, "article_update", "id" to id, "expected_modified" to modified, *arguments)
        }

        fun createDraft(text: String, slug: String = "sales-page"): String = server.articles.createArticle(text, slug).also {
            server.database.dsl
                .update(ARTICLES)
                .set(ARTICLES.DRAFT, true)
                .where(ARTICLES.ID.eq(it))
                .execute()
        }

        fun agentRecords() = server.database.dsl
            .selectFrom(USER_ACTIVITY_LOG)
            .where(USER_ACTIVITY_LOG.IMPERSONATOR.isNotNull)
            .fetch()

        "a new article is a draft and the change is recorded with the marker of the agent" {
            val answer = create("body" to "## Tajný text", "perex" to "Úvod")
            answer.isError shouldBe false
            val id = answer.data.path("id").stringValue()

            val article = server.articles.articleRepository.requireById(id)
            article.draft shouldBe true
            article.title shouldBe "Příliš žluťoučký"
            article.common.createdBy shouldBe "admin"
            val listed = server
                .callTool(admin.access, "article_list")
                .data
                .path("data")
                .path("records")
                .path(0)
            listed.path("draft").booleanValue() shouldBe true

            val record = agentRecords().single()
            record.impersonator shouldBe "agent"
            record.userId shouldBe "admin"
            record.actionType shouldBe "CONTENT_CREATED"
            record.entityType shouldBe "ARTICLE"
            record.entityId shouldBe id
            record.details shouldBe "tool=article_create client=Test agent"
            record.toString() shouldNotContain "Tajný"
        }

        "a text replaced by an agent is in the history by the same rules as in the web editor" {
            val id = createDraft("Text of the user")
            update(id, "body" to "First text of the agent").isError shouldBe false
            server.articles.archivedTexts(id).shouldBeEmpty()

            server.articles.clock.now = server.articles.clock.now
                .minus(Duration.ofDays(3))
            val older = createDraft("Old text of the user", "older")
            server.articles.clock.now = server.articles.clock.now
                .plus(Duration.ofDays(3))
            update(older, "body" to "Text of the agent").isError shouldBe false
            server.articles.archivedTexts(older) shouldContainExactly listOf("Old text of the user")

            val history = server
                .callTool(admin.access, "article_history_list", "article_id" to older)
                .data
                .path("data")
                .path("records")
                .path(0)
            history.path("replaced_by_id").stringValue() shouldBe "admin"
            val version = history.path("version_id").stringValue()
            val former = server.callTool(admin.access, "article_history_get", "article_id" to older, "version_id" to version)
            former.data
                .path("data")
                .path("body")
                .stringValue() shouldBe "Old text of the user"
            server.callTool(admin.access, "article_history_get", "article_id" to id, "version_id" to version).isError shouldBe true
        }

        "an update keeps other attributes" {
            val id = createDraft("Text")
            server.articles.articleService.saveArticle(
                server.articles.edited(id).copy(keywords = "a, b", perex = "Perex", showOnBlog = true),
                ArticleTestServices.ctx("editor")
            )
            update(id, "title" to "New title").isError shouldBe false
            val edited = server.articles.edited(id)
            edited.title shouldBe "New title"
            edited.keywords shouldBe "a, b"
            edited.perex shouldBe "Perex"
            edited.showOnBlog shouldBe true
            edited.bodyEdited shouldBe "Text"
        }

        "a change by somebody else is not overwritten" {
            val id = createDraft("Text")
            val answer = server.callTool(
                admin.access,
                "article_update",
                "id" to id,
                "expected_modified" to "2020-01-01T00:00:00Z",
                "body" to "Text of the agent"
            )
            answer.isError shouldBe true
            answer.data.path("error").stringValue() shouldContain "changed after you read it"
            server.articles.currentText(id) shouldBe "Text"
            agentRecords().shouldBeEmpty()
        }

        "mistakes in blocks are returned with lines and nothing is saved" {
            every { server.articles.articleBlocksService.findErrors(any()) } returns listOf(BlockProblem.error(3, "Unknown block \"x\""))
            try {
                val answer = create("editor" to "blocks", "body" to "Text\n\n::: x\n:::")
                answer.isError shouldBe true
                val problem = answer.data.path("problems").path(0)
                problem.path("line").intValue() shouldBe 3
                problem.path("message").stringValue() shouldBe "Unknown block \"x\""
                server.articles.articleRepository
                    .findAll()
                    .shouldBeEmpty()
            } finally {
                every { server.articles.articleBlocksService.findErrors(any()) } returns emptyList()
            }
        }

        "a text that is nested too deep is refused with an explanation" {
            val answer = create("body" to ">".repeat(20_000) + " x")
            answer.isError shouldBe true
            answer.data.path("error").stringValue() shouldContain "nested too deep"
            server.articles.articleRepository
                .findAll()
                .shouldBeEmpty()
        }

        "scripts from an agent are refused, a script of the administrator can stay" {
            create("body" to "x <script>alert(1)</script>").data.path("error").stringValue() shouldContain "<script>"
            create("body" to "text {onclick=\"alert(1)\"}", "editor" to "markdown").isError shouldBe true
            val script = "<script>own()</script>"
            val id = createDraft("Text $script")
            update(id, "body" to "New text $script").isError shouldBe false
            server.articles.currentText(id) shouldBe "New text $script"
        }

        "a change saved before a failure of the paired document is recorded" {
            val id = createDraft("Text")
            server.database.dsl
                .update(ARTICLES)
                .set(ARTICLES.EXTERNAL_ID, "google-doc")
                .execute()
            every { server.articles.googleDocsService.updateArticleWithGoogleDoc(any(), any()) } returns null
            every { server.articles.googleDocsService.writeGoogleDoc(any(), any()) } throws IllegalStateException("not available")
            try {
                val answer = update(id, "body" to "Text of the agent")
                answer.isError shouldBe true
                answer.data.path("error").stringValue() shouldContain "The article was saved"
                server.articles.currentText(id) shouldBe "Text of the agent"
                agentRecords().single().entityId shouldBe id
            } finally {
                clearMocks(server.articles.googleDocsService)
            }
        }

        "an article stored before a failure of the search index is recorded" {
            every { server.articles.searchIndexer.indexArticle(any()) } throws IllegalStateException("not available")
            try {
                create("body" to "Text").data.path("error").stringValue() shouldContain "The article was saved"
                agentRecords().single().actionType shouldBe "CONTENT_CREATED"
            } finally {
                every { server.articles.searchIndexer.indexArticle(any()) } returns Unit
            }
        }

        "a redactor cannot read, change or publish a public article" {
            val redactor = server.connect("redactor")
            val public = server.articles.createArticle("Public text")
            server.callTool(redactor.access, "article_get", "id" to public).data.toString() shouldNotContain "Public text"
            server
                .callTool(redactor.access, "article_list")
                .data
                .path("data")
                .path("records")
                .size() shouldBe 0

            val answer = server.callTool(redactor.access, "article_create", "title" to "T", "slug" to "draft")
            answer.data.path("draft").booleanValue() shouldBe true
        }

        "an agent of an administrator can read a public article, but not change or publish anything" {
            val public = server.articles.createArticle("Public text")
            server.callTool(admin.access, "article_get", "id" to public).data.toString() shouldContain "Public text"
            val answer = update(public, "body" to "Text of the agent")
            answer.isError shouldBe true
            answer.data.path("error").stringValue() shouldContain "only drafts"
            server.articles.currentText(public) shouldBe "Public text"

            val draft = createDraft("Draft", "draft")
            update(draft, "draft" to false).data.path("error").stringValue() shouldContain "draft is not known"
            create("draft" to false).isError shouldBe true
            update(draft, "body" to "Text of the agent").isError shouldBe false
            server.articles.articleRepository
                .requireById(draft)
                .draft shouldBe true
            agentRecords().single().entityId shouldBe draft
        }

        "wrong arguments are explained and unknown tools refused" {
            val answer = server.callTool(admin.access, "article_create", "slug" to "Bad Slug", "drfat" to true)
            answer.isError shouldBe true
            val error = answer.data.path("error").stringValue()
            listOf("title is required", "slug must match", "drfat is not known").forEach { error shouldContain it }

            server.rpc(admin.access, "tools/call", mapOf("name" to "article_delete")).contentAsString shouldContain "Unknown tool"
        }

        "an unexpected error has no details for the agent" {
            val localisations = server.context.getBean(LocalisationService::class.java)
            every { localisations.findLocalisations(any(), any()) } throws IllegalStateException("password=secret at org.xbery.Internal")
            val answer = server.callTool(admin.access, "localisation_list")
            clearMocks(localisations)
            answer.isError shouldBe true
            answer.data.path("error").stringValue() shouldContain "The operation failed"
            answer.data.toString() shouldNotContain "secret"
        }

        "a localisation cannot break out of an attribute" {
            val localisations = server.context.getBean(LocalisationService::class.java)
            every { localisations.findByKey("menu.url") } returns Localisation("menu.url", "/a")
            listOf("\" onmouseover=\"alert(1)", "javascript:alert(1)", "<script>").forEach { value ->
                withClue(value) { server.callTool(admin.access, "localisation_update", "key" to "menu.url", "value" to value).isError shouldBe true }
            }
            verify(exactly = 0) { localisations.saveLocalisation(any()) }
        }

        "an existing file is not replaced and other types are refused" {
            val media = server.context.getBean(MediaRepository::class.java)
            every { media.findExistingNames(setOf("a.gif")) } returns setOf("a.gif")
            every { media.findExistingNames(setOf("b.gif")) } returns emptySet()
            every { media.storeFile(any(), any(), any(), any(), any(), any(), any()) } returns true
            val gif = "R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7"

            server
                .callTool(
                    admin.access,
                    "media_upload",
                    "filename" to "a.gif",
                    "content_base64" to gif
                ).data
                .path("error")
                .stringValue() shouldContain
                "exists"
            server.callTool(admin.access, "media_upload", "filename" to "a.svg", "content_base64" to "PHN2Zz4=").isError shouldBe true
            verify(exactly = 0) { media.storeFile(any(), any(), any(), any(), any(), any(), any()) }
            server
                .callTool(admin.access, "media_upload", "filename" to "b.gif", "content_base64" to gif)
                .data
                .path("path")
                .stringValue() shouldBe
                "/media/b.gif"
            agentRecords().single().entityId shouldBe "b.gif"
        }

        "a file is sent from the disk by a token that is valid once and only with the access of the agent" {
            val media = server.context.getBean(MediaRepository::class.java)
            every { media.findExistingNames(any()) } returns emptySet()
            every { media.storeFile(any(), any(), any(), any(), any(), any(), any()) } returns true
            clearMocks(media, answers = false)
            val gif = Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7")

            fun announce(agent: AgentTokens): String {
                val answer = server.callTool(agent.access, "media_upload", "filename" to "c.gif")
                answer.data.path("saved").booleanValue() shouldBe false
                return answer.data
                    .path("command")
                    .stringValue()
                    .substringAfter("X-Upload-Token: ")
                    .substringBefore('"')
            }

            fun send(token: String?, content: ByteArray = gif) =
                server.call(put("/mcp/uploads").content(content).apply { token?.let { header("X-Upload-Token", it) } })

            val token = announce(admin)
            agentRecords().shouldBeEmpty()
            send(null).status shouldBe 401
            send("wrong").status shouldBe 401
            val answer = send(token)
            answer.status shouldBe 200
            server.json(answer).path("path").stringValue() shouldBe "/media/c.gif"
            agentRecords().single().entityId shouldBe "c.gif"
            send(token).status shouldBe 401

            send(announce(admin), "<svg onload=alert(1)>".toByteArray()).status shouldBe 400
            send(announce(admin), ByteArray(4 * 1024 * 1024 + 1)).status shouldBe 413
            val lateToken = announce(admin)
            server.context.getBean(AgentAccessService::class.java).revokeAll("admin")
            send(lateToken).status shouldBe 401
            verify(exactly = 1) { media.storeFile(any(), any(), any(), any(), any(), any(), any()) }
        }

        "a request from another website or with a wrong type is refused" {
            val ping = """{"jsonrpc":"2.0","id":1,"method":"ping"}"""

            fun request() = post("/mcp").content(ping).header(HttpHeaders.AUTHORIZATION, "Bearer ${admin.access}")
            server.call(request().contentType("application/json").header("Origin", "https://evil.example.com")).status shouldBe 403
            server.call(request().contentType("application/json").header("Origin", McpTestServer.BASE_URL)).status shouldBe 200
            server.call(request().contentType("text/plain")).status shouldBe 415
        }

        "a too large request is refused before it is read" {
            val request = post("/mcp").contentType("application/json").header(HttpHeaders.AUTHORIZATION, "Bearer ${admin.access}")
            server.call(request.content(ByteArray(6 * 1024 * 1024 + 1))).status shouldBe 413
        }
    })
