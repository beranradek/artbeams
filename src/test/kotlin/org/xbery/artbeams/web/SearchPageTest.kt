package org.xbery.artbeams.web

import freemarker.template.SimpleHash
import freemarker.template.Template
import freemarker.template.TemplateException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.mock.web.MockServletContext
import org.springframework.security.web.csrf.DefaultCsrfToken
import org.springframework.security.web.header.HeaderWriterFilter
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import org.springframework.web.servlet.view.freemarker.FreeMarkerViewResolver
import org.xbery.artbeams.categories.domain.Category
import org.xbery.artbeams.categories.service.CategoryService
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.freemarker.BufferedFreeMarkerView
import org.xbery.artbeams.common.freemarker.FreeMarkerTestConfiguration
import org.xbery.artbeams.config.LocaleConfig
import org.xbery.artbeams.config.service.ConfigService
import org.xbery.artbeams.localisation.repository.LocalisationRepository
import org.xbery.artbeams.search.domain.EntityType
import org.xbery.artbeams.search.domain.SearchResult
import org.xbery.artbeams.search.service.SearchService
import org.xbery.artbeams.users.service.LoginService
import org.xbery.artbeams.web.filter.ContentSecurityPolicyHeaderWriter
import org.xbery.artbeams.web.filter.ContentSecurityPolicyServletFilter
import org.xbery.artbeams.web.filter.RobotsTagServletFilter
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import jakarta.servlet.http.HttpServletResponse

/**
 * Tests of the public search page rendered by the real templates, with Content Security Policy filters.
 * @author Radek Beran
 */
class SearchPageTest :
    StringSpec({
        beforeTest {
            clearMocks(searchService)
            every { searchService.search(any(), any()) } returns emptyList()
        }

        "escapes the query in heading and in message without results" {
            val response = search(PROBE)

            response.status shouldBe 200
            response.contentAsString shouldNotContain PROBE
            response.contentAsString shouldContain "</span>: <strong>'$ESCAPED_PROBE'</strong></h2>"
            response.contentAsString shouldContain "Pro váš dotaz <strong>'$ESCAPED_PROBE'</strong>"
        }

        "escapes the query and found entities in results" {
            every { searchService.search(any(), any()) } returns listOf(
                SearchResult(EntityType.CATEGORY, "c1", "Tea & $PROBE", "About $PROBE", null, "tea", emptyMap(), null, 1)
            )

            val html = search(PROBE).contentAsString

            html shouldNotContain PROBE
            html shouldContain "<a href=\"/kategorie/tea\">Tea &amp; $ESCAPED_PROBE</a>"
        }

        "shows the publish date of articles" {
            val published = LocalDate
                .of(2022, 1, 2)
                .atTime(17, 33)
                .atZone(ZoneId.systemDefault())
                .toInstant()
            every { searchService.search(any(), any()) } returns listOf(
                SearchResult(EntityType.ARTICLE, "a1", "Tea", "About tea", null, "tea", emptyMap(), published, 1)
            )

            search("tea").contentAsString shouldContain "<small class=\"text-muted ms-2\">2. ledna 2022</small>"
        }

        "footer contains categories, also on the page about a missing category" {
            listOf(search("tea"), mockMvc.perform(get("/kategorie/missing").requestAttr("_csrf", CSRF)).andReturn().response).forEach {
                it.characterEncoding = "UTF-8"
                it.contentAsString.substringAfter("<footer class=\"page-footer") shouldContain
                    "<a href=\"/kategorie/healthy-tea\" class=\"footer-link\">Healthy tea</a>"
            }
        }

        "asks for more characters when the query is missing, empty or blank" {
            listOf(null, "", "  ").forEach { query ->
                val response = search(query)

                response.status shouldBe 200
                response.contentAsString shouldContain "Zadejte prosím více znaků."
                response.contentAsString shouldNotContain "FreeMarker"
                response.contentAsString.trimEnd().endsWith("</html>") shouldBe true
            }
            verify(exactly = 0) { searchService.search(any(), any()) }
        }

        "is excluded from search engines and has no canonical URL" {
            val response = search("tea")

            response.getHeader(RobotsTagServletFilter.ROBOTS_TAG_HEADER) shouldBe "noindex, follow"
            response.contentAsString shouldContain "<meta name=\"robots\" content=\"noindex, follow\" />"
            response.contentAsString shouldNotContain "rel=\"canonical\""
        }

        "is in Czech regardless of the Accept-Language header" {
            listOf(null, "en-US,en;q=0.9").forEach { language ->
                search("tea", language).getHeader("Content-Language") shouldBe "cs-CZ"
            }
        }

        "icon links in footer have accessible names" {
            search("tea").contentAsString shouldContain "aria-label=\"Facebook "
        }

        "has its own title with the short name of the website" {
            search("tea").contentAsString shouldContain "<title>Vyhledávání | Example</title>"
        }

        "uses a new nonce for each request, the same in the header and in the page" {
            val nonces = List(2) {
                val response = search("tea")
                val headerNonces = HEADER_NONCE
                    .findAll(
                        response.getHeader(ContentSecurityPolicyHeaderWriter.CSP_HEADER_NAME).orEmpty()
                    ).map { it.groupValues[1] }
                    .toList()
                val scriptNonces = SCRIPT_NONCE.findAll(response.contentAsString).map { it.groupValues[1] }.toList()
                headerNonces.toSet().size shouldBe 1
                scriptNonces.shouldNotBeEmpty()
                scriptNonces.toSet() shouldBe headerNonces.toSet()
                headerNonces.first()
            }

            nonces[0] shouldNotBe nonces[1]
        }

        "failure in the middle of a page writes neither a part of the page nor the error to the response" {
            val view = requireNotNull(context.getBean(FreeMarkerViewResolver::class.java).resolveViewName("search", Locale.ROOT))
            val response = MockHttpServletResponse()
            val incompleteModel = mapOf("xlat" to localisations - "website.locale", "_cspNonce" to "n", "_urlBase" to "", "_url" to "")

            shouldThrow<TemplateException> { view.render(incompleteModel, MockHttpServletRequest(context.servletContext), response) }

            response.isCommitted shouldBe false
            response.contentAsString shouldBe ""
        }

        "view provides the output encoding that is needed to encode URL parameters in templates" {
            val response = MockHttpServletResponse().apply { characterEncoding = "UTF-8" }
            val configuration = context.getBean(freemarker.template.Configuration::class.java)
            val view = object : BufferedFreeMarkerView() {
                public override fun processTemplate(template: Template, model: SimpleHash, response: HttpServletResponse) =
                    super.processTemplate(template, model, response)
            }

            view.processTemplate(
                Template("test", "?search=\${term?url}", configuration),
                SimpleHash(mapOf("term" to "č&$PROBE"), configuration.objectWrapper),
                response
            )

            response.contentAsString shouldBe "?search=%C4%8D%26%3Ci%3Ezz%3C%2Fi%3E"
            // Security headers are written on commit, see BufferedFreeMarkerView
            response.isCommitted shouldBe true
        }
    }) {
    @Configuration
    @EnableWebMvc
    @Import(FreeMarkerTestConfiguration::class, LocaleConfig::class)
    open class TestConfig {
        @Bean
        open fun webController(): WebController {
            val loginService = mockk<LoginService> { every { getLoggedUser(any()) } returns null }
            val configService = mockk<ConfigService> { every { findByKey(any()) } returns null }
            val components = ControllerComponents(loginService, mockk(), localisationRepository, configService, mockk(), categoryService)
            return WebController(
                mockk { every { findLatest(any()) } returns emptyList() },
                categoryService,
                mockk(),
                mockk(),
                components,
                searchService,
                mockk(),
                mockk()
            )
        }
    }

    companion object {
        private const val PROBE = "<i>zz</i>"
        private const val ESCAPED_PROBE = "&lt;i&gt;zz&lt;/i&gt;"
        private val HEADER_NONCE = Regex("'nonce-([^']+)'")
        private val SCRIPT_NONCE = Regex("<script[^>]* nonce=\"([^\"]+)\"")

        private val localisations = FreeMarkerTestConfiguration.defaultLocalisations() +
            mapOf("website.name" to "Example", "website.title" to "Example - articles about tea")
        private val localisationRepository = mockk<LocalisationRepository> { every { getEntries() } returns localisations }
        private val searchService = mockk<SearchService>()
        private val categoryService = mockk<CategoryService> {
            every { findCategories() } returns listOf(Category.Empty.copy(slug = "healthy-tea", title = "Healthy tea"))
            every { findBySlug(any()) } returns null
        }
        private val CSRF = DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "token")

        private val context by lazy {
            AnnotationConfigWebApplicationContext().apply {
                servletContext = MockServletContext()
                register(TestConfig::class.java)
                refresh()
            }
        }

        private val mockMvc: MockMvc by lazy {
            MockMvcBuilders
                .webAppContextSetup(context)
                .addFilters<DefaultMockMvcBuilder>(
                    ContentSecurityPolicyServletFilter(),
                    RobotsTagServletFilter(),
                    HeaderWriterFilter(listOf(ContentSecurityPolicyHeaderWriter()))
                ).build()
        }

        private fun search(query: String?, language: String? = null): MockHttpServletResponse {
            val request = get("/search").requestAttr("_csrf", CSRF)
            query?.let { request.param("query", it) }
            language?.let { request.header("Accept-Language", it) }
            return mockMvc
                .perform(request)
                .andReturn()
                .response
                .apply { characterEncoding = "UTF-8" }
        }
    }
}
