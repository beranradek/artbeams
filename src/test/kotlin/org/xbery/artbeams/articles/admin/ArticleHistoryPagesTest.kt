package org.xbery.artbeams.articles.admin

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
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
import org.xbery.artbeams.articles.domain.ArchivedArticleText
import org.xbery.artbeams.articles.domain.ArchivedArticleTextInfo
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleEditorService
import org.xbery.artbeams.articles.service.ArticleHistoryService
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.error.NotFoundException
import org.xbery.artbeams.common.freemarker.FreeMarkerTestConfiguration
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.overview.ResultPage
import org.xbery.artbeams.config.SecurityConfig
import org.xbery.artbeams.localisation.repository.LocalisationRepository
import org.xbery.artbeams.users.domain.User
import org.xbery.artbeams.users.security.LoginActivityHandler
import org.xbery.artbeams.users.service.LoginService
import org.xbery.artbeams.web.filter.ContentSecurityPolicyServletFilter
import java.time.Instant
import jakarta.servlet.Filter

/** Pages of the text history with real templates and security configuration, services are mocks. */
class ArticleHistoryPagesTest :
    StringSpec({
        lateinit var context: AnnotationConfigWebApplicationContext
        lateinit var mockMvc: MockMvc

        beforeSpec {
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
        afterSpec { context.close() }
        beforeTest {
            clearMocks(articleService, historyService)
            every { articleService.findEditedArticle(any(), any(), any()) } throws NotFoundException("Article was not found")
            every { articleService.findEditedArticle(ID, any(), any()) } returns article
            every { articleService.findEditedArticle(OTHER_ID, any(), any()) } returns article.copy(id = OTHER_ID)
            every { historyService.hasHistory(any()) } answers { firstArg<String>() == ID }
            every { historyService.findVersions(ID, any()) } returns ResultPage(listOf(version.info), Pagination(0, 20, 1))
            every { historyService.requireVersion(any(), any()) } throws NotFoundException("Version was not found")
            every { historyService.requireVersion(ID, VERSION_ID) } returns version
            every { historyService.findUserLogins(any()) } returns mapOf("editor" to "jana", "admin" to "radek")
        }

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

        "icon is shown to an administrator only when a history exists" {

            call(get("/admin/articles/$OTHER_ID/edit"), session("admin")).contentAsString shouldNotContain "/history\""
            call(get("/admin/articles/0/edit"), session("admin")).contentAsString shouldNotContain "/history\""
            call(get("/admin/articles/$ID/edit"), session("admin")).contentAsString shouldContain "href=\"/admin/articles/$ID/history\""

            every { articleService.findEditedArticle(ID, any(), any()) } returns article.copy(draft = true)
            val redactorResponse = call(get("/admin/articles/$ID/edit"), session("redactor"))
            redactorResponse.status shouldBe 200
            redactorResponse.contentAsString shouldNotContain "/history\""
        }

        "list and comparison show the source of texts escaped" {

            val list = call(get("/admin/articles/$ID/history"), session("admin"))
            list.status shouldBe 200
            list.contentAsString shouldContain "/admin/articles/$ID/history/$VERSION_ID/restore\" method=\"POST\""
            list.contentAsString shouldContain "data-confirm=\"Restore the text"
            list.contentAsString shouldContain "jana"

            val detail = call(get("/admin/articles/$ID/history/$VERSION_ID"), session("admin"))
            detail.status shouldBe 200
            detail.contentAsString shouldNotContain PROBE
            detail.contentAsString shouldContain ESCAPED_PROBE
            detail.contentAsString shouldContain "&lt;/pre&gt;</pre>"
            detail.contentAsString shouldContain "admin-diff-line admin-diff-removed"
        }

        "history is only for administrators and restore needs a CSRF token" {
            val urls = listOf("/admin/articles/$ID/history", "/admin/articles/$ID/history/$VERSION_ID")
            val restoreUrl = "/admin/articles/$ID/history/$VERSION_ID/restore"

            listOf("redactor", "member").forEach { role ->
                val session = session(role)
                urls.forEach { call(get(it), session).status shouldBe 403 }
            }
            // Redactor with own valid token
            val redactor = session("redactor")
            val redactorToken = csrf(call(get("/admin/articles/0/edit"), redactor).contentAsString)
            call(post(restoreUrl).param("_csrf", redactorToken), redactor).status shouldBe 403

            urls.forEach { call(get(it), session(null)).redirectedUrl.orEmpty() shouldContain "/login" }
            call(post(restoreUrl), session("admin")).status shouldBe 403
            call(get(restoreUrl), session("admin")).status shouldBe 405
            verify(exactly = 0) { articleService.restoreArticleText(any(), any(), any()) }
        }

        "administrator restores a version" {
            every { articleService.restoreArticleText(ID, VERSION_ID, any()) } returns mockk()
            val admin = session("admin")
            val token = csrf(call(get("/admin/articles/$ID/history/$VERSION_ID"), admin).contentAsString)

            val response = call(post("/admin/articles/$ID/history/$VERSION_ID/restore").param("_csrf", token), admin)

            response.redirectedUrl shouldBe "/admin/articles/$ID/edit?saveWithinEditor=1"
            verify(exactly = 1) { articleService.restoreArticleText(ID, VERSION_ID, any()) }
        }

        "failed update of the external document is reported on the page of the version" {
            // The text is already restored when the external document fails.
            every { articleService.restoreArticleText(ID, VERSION_ID, any()) } answers {
                every { articleService.findEditedArticle(ID, any(), any()) } returns
                    article.copy(externalId = "google-doc", bodyEdited = version.bodyEdited)
                throw IllegalStateException("Google is not available")
            }
            val admin = session("admin")
            val token = csrf(call(get("/admin/articles/$ID/history"), admin).contentAsString)

            val result = mockMvc
                .perform(post("/admin/articles/$ID/history/$VERSION_ID/restore").param("_csrf", token).session(admin))
                .andReturn()

            result.response.redirectedUrl shouldBe "/admin/articles/$ID/history/$VERSION_ID"
            val page = call(get("/admin/articles/$ID/history/$VERSION_ID").flashAttrs(result.flashMap), admin).contentAsString
            page shouldContain "Google is not available"
            page shouldContain "This version is the same as the current text."
            page shouldContain "/history/$VERSION_ID/restore\""
            page shouldContain "The paired external document will be overwritten"
        }

        "unknown version and article are not found" {
            call(get("/admin/articles/$ID/history/unknown"), session("admin")).status shouldBe 404
            call(get("/admin/articles/$OTHER_ID/history/$VERSION_ID"), session("admin")).status shouldBe 404
            call(get("/admin/articles/unknown/history"), session("admin")).status shouldBe 404
        }
    }) {
    @Configuration
    @Import(FreeMarkerTestConfiguration::class, SecurityConfig::class)
    open class TestConfig {
        @Bean
        open fun loginActivityHandler(): LoginActivityHandler = mockk(relaxed = true)

        @Bean
        open fun components(): ControllerComponents {
            val loginService = mockk<LoginService> {
                every { getLoggedUser(any()) } returns
                    User(AssetAttributes.EMPTY.copy(id = "admin"), "admin", "", "", "", null, emptyList())
            }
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
                articleService,
                ArticleEditorService(articleService, mockk()),
                historyService,
                mockk(),
                mockk { every { samples } returns emptyList() },
                mockk { every { findCategories() } returns emptyList() },
                mockk(),
                mockk { every { findAll() } returns emptyList() },
                context,
                components
            )

        @Bean
        open fun historyController(components: ControllerComponents) =
            ArticleHistoryAdminController(articleService, historyService, components)
    }

    companion object {
        private const val PROBE = "<script>alert(1)</script>"
        private const val ESCAPED_PROBE = "&lt;script&gt;alert(1)&lt;/script&gt;"
        private val CSRF_INPUT = Regex("name=\"_csrf\" value=\"([^\"]+)\"")
        private const val ID = "a1"
        private const val OTHER_ID = "a2"
        private const val VERSION_ID = "v1"
        private val articleService = mockk<ArticleService>()
        private val historyService = mockk<ArticleHistoryService>()
        private val article = Article.EmptyEdited.copy(id = ID, slug = "sales-page", title = "Sales page", bodyEdited = "$PROBE new")
        private val version = ArchivedArticleText(
            ArchivedArticleTextInfo(
                id = VERSION_ID,
                articleId = ID,
                editor = "markdown",
                validFrom = Instant.parse("2026-12-01T10:00:00Z"),
                validTo = Instant.parse("2026-12-10T10:00:00Z"),
                authorId = "editor",
                replacedBy = "admin",
                size = 40
            ),
            "$PROBE old </textarea></pre>"
        )
    }
}
