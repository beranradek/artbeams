package org.xbery.artbeams.articles.admin

import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.context.ApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.mock.web.MockHttpSession
import org.springframework.mock.web.MockServletContext
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextImpl
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext
import org.xbery.artbeams.articles.ArticleTestServices
import org.xbery.artbeams.articles.agent.ArticleEditingAgent
import org.xbery.artbeams.articles.domain.ArticleSavedEvent
import org.xbery.artbeams.articles.service.ArticleEditorService
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.freemarker.FreeMarkerTestConfiguration
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.config.SecurityConfig
import org.xbery.artbeams.localisation.repository.LocalisationRepository
import org.xbery.artbeams.users.security.LoginActivityHandler
import org.xbery.artbeams.users.service.LoginService
import org.xbery.artbeams.web.filter.ContentSecurityPolicyServletFilter
import java.time.Instant
import jakarta.servlet.Filter

/** Pages of the text history with real templates, security configuration, services and database. */
@EnabledIf(DockerCondition::class)
class ArticleHistoryPagesTest :
    StringSpec({
        lateinit var context: AnnotationConfigWebApplicationContext
        lateinit var mockMvc: MockMvc

        beforeSpec {
            database = TestDatabase()
            services = ArticleTestServices(database)
            context = AnnotationConfigWebApplicationContext().apply {
                servletContext = MockServletContext()
                register(TestConfig::class.java)
                refresh()
            }
            mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .addFilters<DefaultMockMvcBuilder>(
                    ContentSecurityPolicyServletFilter(),
                    context.getBean("springSecurityFilterChain", Filter::class.java)
                ).build()
        }
        afterSpec {
            context.close()
            database.close()
        }
        beforeTest { services.reset() }

        fun session(authority: String?) = MockHttpSession(context.servletContext).apply {
            authority?.let {
                val token = UsernamePasswordAuthenticationToken("admin", null, listOf(SimpleGrantedAuthority(it)))
                setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, SecurityContextImpl(token))
            }
        }

        fun call(request: MockHttpServletRequestBuilder, session: MockHttpSession): MockHttpServletResponse = mockMvc
            .perform(request.session(session))
            .andReturn()
            .response
            .apply { characterEncoding = "UTF-8" }

        fun csrf(html: String) = requireNotNull(CSRF_INPUT.find(html)).groupValues[1]

        fun articleWithHistory(): Pair<String, String> {
            val id = services.createArticle("$PROBE old </textarea></pre>")
            services.saveText(id, "$PROBE new", "2026-12-10T10:00:00Z")
            services.clock.now = Instant.parse("2026-12-10T10:05:00Z")
            return id to services
                .versions(id)
                .single()
                .info.id
        }

        "icon is shown to an administrator only when a history exists" {
            val withoutHistory = services.createArticle("T0", "other")
            val (id, _) = articleWithHistory()

            call(get("/admin/articles/$withoutHistory/edit"), session("admin")).contentAsString shouldNotContain "/history\""
            call(get("/admin/articles/0/edit"), session("admin")).contentAsString shouldNotContain "/history\""
            call(get("/admin/articles/$id/edit"), session("admin")).contentAsString shouldContain "href=\"/admin/articles/$id/history\""

            services.articleService.saveArticle(services.edited(id).copy(draft = true), ArticleTestServices.ctx("admin"))
            val redactorResponse = call(get("/admin/articles/$id/edit"), session("redactor"))
            redactorResponse.status shouldBe 200
            redactorResponse.contentAsString shouldNotContain "/history\""
        }

        "list and comparison show the source of texts escaped" {
            val (id, versionId) = articleWithHistory()

            val list = call(get("/admin/articles/$id/history"), session("admin"))
            list.status shouldBe 200
            list.contentAsString shouldContain "/admin/articles/$id/history/$versionId/restore\" method=\"POST\""
            list.contentAsString shouldContain "data-confirm=\"Restore the text"
            list.contentAsString shouldContain "jana"

            val detail = call(get("/admin/articles/$id/history/$versionId"), session("admin"))
            detail.status shouldBe 200
            detail.contentAsString shouldNotContain PROBE
            detail.contentAsString shouldContain ESCAPED_PROBE
            detail.contentAsString shouldContain "&lt;/pre&gt;</pre>"
            detail.contentAsString shouldContain "admin-diff-line admin-diff-removed"
        }

        "history is only for administrators and restore needs a CSRF token" {
            val (id, versionId) = articleWithHistory()
            val urls = listOf("/admin/articles/$id/history", "/admin/articles/$id/history/$versionId")
            val restoreUrl = "/admin/articles/$id/history/$versionId/restore"

            listOf("redactor", "member").forEach { role ->
                val session = session(role)
                urls.forEach { call(get(it), session).status shouldBe 403 }
            }
            // Redactor with own valid token
            val redactor = session("redactor")
            val redactorToken = csrf(call(get("/admin/articles"), redactor).contentAsString)
            call(post(restoreUrl).param("_csrf", redactorToken), redactor).status shouldBe 403

            urls.forEach { call(get(it), session(null)).redirectedUrl.orEmpty() shouldContain "/login" }
            call(post(restoreUrl), session("admin")).status shouldBe 403
            call(get(restoreUrl), session("admin")).status shouldBe 405
            services.currentText(id) shouldBe "$PROBE new"
        }

        "administrator restores a version" {
            val (id, versionId) = articleWithHistory()
            val admin = session("admin")
            val token = csrf(call(get("/admin/articles/$id/history/$versionId"), admin).contentAsString)

            val response = call(post("/admin/articles/$id/history/$versionId/restore").param("_csrf", token), admin)

            response.redirectedUrl shouldBe "/admin/articles/$id/edit?saveWithinEditor=1"
            services.currentText(id) shouldBe "$PROBE old </textarea></pre>"
            services.archivedTexts(id).last() shouldBe "$PROBE new"
        }

        "failed update of the external document is reported on the page of the version" {
            val (id, versionId) = articleWithHistory()
            services.articleService.saveArticle(services.edited(id).copy(externalId = "google-doc"), ArticleTestServices.ctx("admin"))
            every { services.googleDocsService.writeGoogleDoc("google-doc", any()) } throws IllegalStateException("Google is not available")
            val admin = session("admin")
            val token = csrf(call(get("/admin/articles/$id/history"), admin).contentAsString)

            clearMocks(services.searchIndexer, services.eventPublisher)

            val result = mockMvc
                .perform(post("/admin/articles/$id/history/$versionId/restore").param("_csrf", token).session(admin))
                .andReturn()

            result.response.redirectedUrl shouldBe "/admin/articles/$id/history/$versionId"
            verify(exactly = 1) { services.searchIndexer.indexArticle(any()) }
            verify(exactly = 1) { services.eventPublisher.publishEvent(any<ArticleSavedEvent>()) }
            val page = call(get("/admin/articles/$id/history/$versionId").flashAttrs(result.flashMap), admin).contentAsString
            page shouldContain "Google is not available"
            page shouldContain "This version is the same as the current text."
            page shouldContain "/history/$versionId/restore\""
            page shouldContain "The paired external document will be overwritten"
            services.archivedTexts(id).last() shouldBe "$PROBE new"
        }

        "unknown version and article are not found" {
            val (id, versionId) = articleWithHistory()
            val other = services.createArticle("Other", "other")
            call(get("/admin/articles/$id/history/unknown"), session("admin")).status shouldBe 404
            call(get("/admin/articles/$other/history/$versionId"), session("admin")).status shouldBe 404
            call(get("/admin/articles/unknown/history"), session("admin")).status shouldBe 404
        }

        "text proposed by the editing agent is saved by the edit form, so the replaced text is archived" {
            val id = services.createArticle("Text before the agent")
            services.clock.now = Instant.parse("2026-12-10T10:00:00Z")
            val proposal = requireNotNull(
                ArticleEditingAgent(mockk(relaxed = true), mockk(relaxed = true))
                    .extractArticleContent("Here it is:\n```\n" + "Text from the agent. ".repeat(20) + "\n```")
            )
            val admin = session("admin")
            val form = call(get("/admin/articles/$id/edit"), admin).contentAsString

            val response = call(
                post("/admin/articles/save")
                    .param("_csrf", csrf(form))
                    .param("article-id", id)
                    .param("article-slug", "sales-page")
                    .param("article-title", "Sales page")
                    .param("article-perex", "Perex")
                    .param("article-bodyEdited", proposal)
                    .param("article-editor", "markdown")
                    .param("article-validFrom", "1.1.2026 10:00")
                    .param("article-keywords", "")
                    .param("article-showOnBlog", "true")
                    .param("article-draft", "false")
                    .param("save", ""),
                admin
            )

            response.redirectedUrl.orEmpty() shouldStartWith "/admin/articles/$id/edit"
            services.currentText(id) shouldContain "Text from the agent."
            services.archivedTexts(id).shouldContainExactly("Text before the agent")
        }
    }) {
    @Configuration
    @Import(FreeMarkerTestConfiguration::class, SecurityConfig::class)
    open class TestConfig {
        @Bean
        open fun loginActivityHandler(): LoginActivityHandler = mockk(relaxed = true)

        @Bean
        open fun components(): ControllerComponents {
            val loginService = mockk<LoginService> { every { getLoggedUser(any()) } returns ArticleTestServices.user("admin") }
            val localisations = mockk<LocalisationRepository> {
                every { getEntries() } returns FreeMarkerTestConfiguration.defaultLocalisations()
                every { getLoadedEntries() } returns FreeMarkerTestConfiguration.defaultLocalisations()
            }
            return ControllerComponents(
                loginService,
                mockk(),
                localisations,
                mockk { every { findByKey(any()) } returns null },
                mockk(),
                mockk { every { findCategories() } returns emptyList() }
            )
        }

        @Bean
        open fun articleController(components: ControllerComponents, context: ApplicationContext) =
            ArticleAdminController(
                services.articleService,
                ArticleEditorService(services.articleService, mockk()),
                services.historyService,
                services.articleBlocksService,
                mockk { every { samples } returns emptyList() },
                mockk { every { findCategories() } returns emptyList() },
                mockk(),
                mockk { every { findAll() } returns emptyList() },
                context,
                components
            )

        @Bean
        open fun historyController(components: ControllerComponents) =
            ArticleHistoryAdminController(services.articleService, services.historyService, components)
    }

    companion object {
        private const val PROBE = "<script>alert(1)</script>"
        private const val ESCAPED_PROBE = "&lt;script&gt;alert(1)&lt;/script&gt;"
        private val CSRF_INPUT = Regex("name=\"_csrf\" value=\"([^\"]+)\"")
        private lateinit var database: TestDatabase
        private lateinit var services: ArticleTestServices
    }
}
