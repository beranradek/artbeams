package org.xbery.artbeams.articles.admin

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldHaveSize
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
import org.springframework.web.util.HtmlUtils
import org.xbery.artbeams.articles.ArticleTestServices
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleBlocksService
import org.xbery.artbeams.articles.service.ArticleEditorService
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.blocks.service.BlockArticleRenderer
import org.xbery.artbeams.blocks.service.BlockImageChecker
import org.xbery.artbeams.blocks.service.BlockParser
import org.xbery.artbeams.blocks.service.BlockRenderer
import org.xbery.artbeams.blocks.service.BlockSamples
import org.xbery.artbeams.blocks.service.BlockTypeRegistry
import org.xbery.artbeams.blocks.service.BlockValidator
import org.xbery.artbeams.blocks.service.GeneralBlockTypes
import org.xbery.artbeams.blocks.service.StrictMarkdown
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.freemarker.FreeMarkerTestConfiguration
import org.xbery.artbeams.common.json.ObjectMappers
import org.xbery.artbeams.config.SecurityConfig
import org.xbery.artbeams.faq.service.FaqService
import org.xbery.artbeams.localisation.repository.LocalisationRepository
import org.xbery.artbeams.media.repository.MediaRepository
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.salespages.service.SalesBlockTypes
import org.xbery.artbeams.salespages.service.SalesPageService
import org.xbery.artbeams.salespages.service.SalesPageValidator
import org.xbery.artbeams.testimonials.service.TestimonialService
import org.xbery.artbeams.users.security.LoginActivityHandler
import org.xbery.artbeams.web.filter.ContentSecurityPolicyServletFilter
import tools.jackson.databind.JsonNode
import java.math.BigDecimal
import jakarta.servlet.Filter

/**
 * Editing of a text with blocks: preview, save and help, with real templates and security configuration.
 * @author Radek Beran
 */
class ArticleBlocksPagesTest :
    StringSpec({
        val context = AnnotationConfigWebApplicationContext().apply {
            servletContext = MockServletContext()
            register(TestConfig::class.java)
            refresh()
        }
        val mockMvc: MockMvc = MockMvcBuilders
            .webAppContextSetup(context)
            .addFilters<DefaultMockMvcBuilder>(
                ContentSecurityPolicyServletFilter(),
                context.getBean("springSecurityFilterChain", Filter::class.java)
            ).build()
        afterSpec { context.close() }
        beforeTest { clearMocks(articleService, answers = false) }

        fun session(authority: String) = MockHttpSession(context.servletContext).apply {
            val token = UsernamePasswordAuthenticationToken("user", null, listOf(SimpleGrantedAuthority(authority)))
            setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, SecurityContextImpl(token))
        }

        fun call(request: MockHttpServletRequestBuilder, session: MockHttpSession): MockHttpServletResponse = mockMvc
            .perform(request.session(session))
            .andReturn()
            .response
            .apply { characterEncoding = "UTF-8" }

        fun send(url: String, parameters: Map<String, String>, role: String = "admin"): MockHttpServletResponse {
            val session = session(role)
            val form = call(get("/admin/articles/0/edit"), session).contentAsString
            val token = CSRF_INPUT
                .find(form)
                ?.groupValues
                ?.get(1)
                .orEmpty()
            val request = post(url).param("_csrf", token)
            parameters.forEach { (name, value) -> request.param(name, value) }
            return call(request, session)
        }

        fun preview(text: String, slug: String = "kniha", state: String = "", showOnBlog: String = "false"): JsonNode {
            val response = send(
                "/admin/articles/preview",
                mapOf(
                    "slug" to slug,
                    "title" to "Titulek <b>",
                    "text" to text,
                    "state" to state,
                    "showOnBlog" to showOnBlog
                )
            )
            response.status shouldBe 200
            return ObjectMappers.DEFAULT_MAPPER.readTree(response.contentAsString)
        }

        fun JsonNode.messages(): List<String> = get("problems").toList().map { problem ->
            "${problem.get("severity").asString()} ${problem.get("line").asInt()}: ${problem.get("message").asString()}"
        }

        fun save(text: String, slug: String, externalId: String = "", role: String = "admin") = send(
            "/admin/articles/save",
            mapOf(
                "article-id" to "0",
                "article-slug" to slug,
                "article-title" to "Titulek",
                "article-perex" to "",
                "article-bodyEdited" to text,
                "article-editor" to "blocks",
                "article-externalId" to externalId,
                "article-validFrom" to "1.1.2026 10:00",
                "article-keywords" to "",
                "article-showOnBlog" to "true",
                "article-draft" to "true"
            ),
            role
        )

        "preview of a product shows the page in the chosen state" {
            val text = "::: offer button=\"Koupit\"\nBrzy\n:::\n::: hero\n# Slib {{price}}\n:::\n::: cta\n:::"

            preview(text).let {
                it.get("isProductPage").asBoolean() shouldBe true
                it.get("state").asString() shouldBe "COMING_SOON"
                it.get("html").asString() shouldContain "<h1>Slib 490"
                it.get("html").asString() shouldContain "Brzy"
                it.messages().shouldBeEmpty()
            }
            preview(text, state = "FOR_SALE").let {
                it.get("state").asString() shouldBe "FOR_SALE"
                it.get("html").asString() shouldContain "href=\"/produkt/kniha/objednavka\""
            }
        }

        "preview of an ordinary article uses its page, without the count of visits" {
            val preview = preview("::: author\nA <script>alert(1)</script>\n:::\nB\n\n::: text tone=\"tint\"\nC\n:::", slug = "clanek")
            val html = preview.get("html").asString()

            preview.get("isProductPage").asBoolean() shouldBe false
            preview.get("state") shouldBe null
            html shouldContain "<div class=\"blocks blocks--article\">"
            html shouldContain "/static/css/blocks.css"
            Regex("b-section--(\\w+)").findAll(html).map { it.groupValues[1] }.toList() shouldBe listOf("white", "white", "tint")
            html shouldContain "Titulek &lt;b&gt;"
            html shouldNotContain "<script>alert(1)"
            html shouldNotContain "googletagmanager"
            preview.messages() shouldBe listOf("ERROR 2: HTML is not allowed here: <script>", "ERROR 2: HTML is not allowed here: </script>")
        }

        "article on the blog has the sidebar also in the preview" {
            preview("Text", slug = "clanek").get("html").asString() shouldNotContain "col-lg-8"
            preview("Text", slug = "clanek", showOnBlog = "true").get("html").asString() shouldContain "col-lg-8"
        }

        "free product has only one state" {
            val preview = preview("::: cta\n:::", slug = "zdarma", state = "COMING_SOON")

            preview.get("state").asString() shouldBe "FREE"
            preview.get("html").asString() shouldContain "id=\"formular\""
        }

        "stored HTML of an article has the blocks, of a product only its texts" {
            val service = context.getBean(ArticleBlocksService::class.java)

            service.toHtml("::: checklist\n- A\n:::", "clanek") shouldContain "b-type-checklist"
            service.toHtml("::: price\nA {{price}}\n:::", "kniha").trim() shouldBe "<p>A {{price}}</p>"
        }

        "stored HTML of an article has the gallery with its heading and the small facts" {
            val service = context.getBean(ArticleBlocksService::class.java)

            service.toHtml("::: images gallery=\"true\"\n## Ukázka\n![A](/media/a.jpg)\n:::", "clanek").let {
                it shouldContain "<h2>Ukázka</h2>"
                it shouldContain "data-gallery=\"photos\""
                it shouldContain "<a href=\"/media/a.jpg?size=1200\""
            }
            service.toHtml("::: facts layout=\"hero\"\n### A\n### B\n### C\n:::", "clanek") shouldContain "<ul class=\"b-small-facts\">"
        }

        "line ends of a form are counted once" {
            ArticleBlocksService.isTooLong("a\r\n".repeat(50_000)) shouldBe false
            ArticleBlocksService.isTooLong("a\n".repeat(50_000) + "a") shouldBe true
        }

        "preview warns about data that do not exist" {
            val text = "::: offer\n:::\n::: hero image=\"/media/chybi%20zde.jpg\"\n# A\n:::\n::: faq\n:::\n::: testimonials\n:::\n" +
                "![A](/media/je.jpg?size=400#left)\n\n![B](/static/images/neni.jpg)\n![C](/static/images/header.jpg)\n::: cta\n:::"

            preview(text).messages() shouldBe listOf(
                "WARNING 3: Image /media/chybi zde.jpg does not exist.",
                "WARNING 6: Block \"faq\" is not shown. The product has no questions and answers.",
                "WARNING 8: Block \"testimonials\" is not shown. The product has no published testimonials.",
                "WARNING 12: Image /static/images/neni.jpg does not exist."
            )
        }

        "separate page of the preview has the security policy of public pages" {
            val response = send("/admin/articles/preview/page", mapOf("slug" to "kniha", "title" to "A", "text" to "Text"))

            response.status shouldBe 200
            response.contentAsString shouldContain "class=\"blocks sales-page\""
            val nonce = Regex("<script nonce=\"([^\"]+)\"").find(response.contentAsString)?.groupValues?.get(1)
            response.getHeader("Content-Security-Policy").orEmpty() shouldContain "'nonce-$nonce'"
        }

        "preview is only for those who can edit articles, with a token and a limited text" {
            val parameters = mapOf("slug" to "kniha", "title" to "A", "text" to "Text")

            listOf("/admin/articles/preview", "/admin/articles/preview/page").forEach { url ->
                send(url, parameters, "redactor").status shouldBe 200
                send(url, parameters, "member").status shouldBe 403
                call(post(url).param("text", "A"), session("admin")).status shouldBe 403
                send(url, parameters + ("text" to "a".repeat(100_001))).status shouldBe 400
            }
        }

        "article with mistakes is not saved and its text stays in the form" {
            val response = save("# A\n\n::: price\n<b>x</b>\n:::", "clanek", externalId = "google-doc")

            response.status shouldBe 200
            val html = response.contentAsString
            html shouldContain "Line 1: External ID must be empty."
            html shouldContain "Line 3: Block &quot;price&quot; can be used only on the page of a product."
            html shouldContain "Line 4: HTML is not allowed here: &lt;b&gt;"
            html shouldContain "::: price\n&lt;b&gt;x&lt;/b&gt;\n:::</textarea>"
            html shouldContain "<option value=\"blocks\" selected>"
            verify(exactly = 0) { articleService.saveArticle(any(), any()) }
        }

        "text with warnings is saved, also by a redactor" {
            save("::: price\n[Doplňte]\n:::", "kniha").redirectedUrl shouldBe "/admin/articles"
            save("Text", "clanek", role = "redactor").redirectedUrl shouldBe "/admin/articles"
            verify(exactly = 2) { articleService.saveArticle(match { it.editor == "blocks" }, any()) }
        }

        "previews in the editor are in frames where no script runs and no form is sent" {
            val html = call(get("/admin/articles/0/edit"), session("admin")).contentAsString

            Regex("<iframe[^>]*>").findAll(html).map { it.value }.toList().let { frames ->
                frames shouldHaveSize 2
                frames.forEach { it shouldContain "sandbox=\"allow-same-origin\"" }
            }
        }

        "editor has samples of blocks" {
            val html = call(get("/admin/articles/0/edit"), session("admin")).contentAsString
            val json = Regex("data-block-samples=\"([^\"]*)\"")
                .find(html)
                ?.groupValues
                ?.get(1)
                .orEmpty()
            val samples = ObjectMappers.DEFAULT_MAPPER.readTree(
                org.springframework.web.util.HtmlUtils
                    .htmlUnescape(json)
            )

            samples.toList() shouldHaveSize 17
            samples.filter { it.get("isForProduct").asBoolean() }.map { it.get("name").asString() } shouldContain "hero"
        }

        "help describes all blocks" {
            val response = call(get("/admin/articles/blocks-help"), session("redactor"))

            response.status shouldBe 200
            response.contentAsString shouldContain "<code>{{price}}</code>"
            Regex("<h2 class=\"h4\">").findAll(response.contentAsString).toList() shouldHaveSize 17
        }
    }) {
    @Configuration
    @Import(FreeMarkerTestConfiguration::class, SecurityConfig::class)
    open class TestConfig {
        private val registry = BlockTypeRegistry(listOf(GeneralBlockTypes(), SalesBlockTypes()))
        private val markdown = StrictMarkdown()
        private val samples = BlockSamples(registry)
        private val localisations = mockk<LocalisationRepository> {
            every { getEntries() } returns FreeMarkerTestConfiguration.defaultLocalisations()
            every { getLoadedEntries() } returns FreeMarkerTestConfiguration.defaultLocalisations()
        }

        @Bean
        open fun loginActivityHandler(): LoginActivityHandler = mockk(relaxed = true)

        @Bean
        open fun components(freeMarker: freemarker.template.Configuration) = ControllerComponents(
            mockk { every { getLoggedUser(any()) } returns ArticleTestServices.user("admin") },
            mockk(),
            localisations,
            mockk { every { findByKey(any()) } returns mockk { every { entryValue } returns "G-TEST" } },
            freeMarker,
            mockk { every { findCategories() } returns emptyList() }
        )

        @Bean
        open fun salesPageService() = SalesPageService(
            BlockParser(registry),
            BlockRenderer(markdown),
            mockk<TestimonialService> { every { findPublished(any()) } returns emptyList() },
            mockk<FaqService> { every { findByEntity(any(), any()) } returns emptyList() }
        )

        @Bean
        open fun articleBlocksService(salesPageService: SalesPageService, freeMarker: freemarker.template.Configuration) = ArticleBlocksService(
            BlockParser(registry),
            BlockValidator(markdown),
            BlockImageChecker(markdown, mockk<MediaRepository> { every { findExistingNames(any()) } returns setOf("je.jpg") }),
            BlockArticleRenderer(BlockParser(registry), BlockRenderer(markdown), localisations, freeMarker),
            SalesPageValidator(BlockValidator(markdown), markdown),
            salesPageService,
            mockk<ProductService> {
                every { findBySlug(any()) } returns null
                every { findBySlug("kniha") } returns PRODUCT
                every { findBySlug("zdarma") } returns PRODUCT.copy(slug = "zdarma", priceRegular = Price.ZERO)
            }
        )

        @Bean
        open fun articleController(components: ControllerComponents, blocks: ArticleBlocksService, context: ApplicationContext) =
            ArticleAdminController(
                articleService,
                ArticleEditorService(articleService, mockk()),
                mockk(relaxed = true),
                blocks,
                samples,
                mockk { every { findCategories() } returns emptyList() },
                mockk(),
                mockk { every { findAll() } returns emptyList() },
                context,
                components
            )

        @Bean
        open fun previewController(components: ControllerComponents, blocks: ArticleBlocksService, salesPageService: SalesPageService) =
            ArticlePreviewController(blocks, salesPageService, samples, components)
    }

    companion object {
        private val CSRF_INPUT = Regex("name=\"_csrf\" value=\"([^\"]+)\"")
        private val PRODUCT = Product.Empty.copy(
            common = AssetAttributes.EMPTY.copy(id = "p1"),
            slug = "kniha",
            title = "Kniha",
            priceRegular = Price(BigDecimal("490"), "CZK")
        )
        private val articleService = mockk<ArticleService> { every { saveArticle(any(), any()) } returns Article.Empty }
    }
}
