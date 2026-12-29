package org.xbery.artbeams.products.controller

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.mock.web.MockServletContext
import org.springframework.security.web.csrf.DefaultCsrfToken
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import org.springframework.web.util.HtmlUtils
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.common.access.domain.EntityKey
import org.xbery.artbeams.common.access.service.UserAccessService
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.freemarker.FreeMarkerTestConfiguration
import org.xbery.artbeams.config.LocaleConfig
import org.xbery.artbeams.faq.domain.FaqEntityType
import org.xbery.artbeams.faq.domain.FaqEntry
import org.xbery.artbeams.faq.service.FaqService
import org.xbery.artbeams.localisation.repository.LocalisationRepository
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductPageService
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.web.filter.ContentSecurityPolicyServletFilter
import java.math.BigDecimal

/**
 * Tests of the product detail page rendered by the real templates.
 *
 * The file sales-page-words.txt contains all words of the page of the paid e-book. They are texts of the owner. A change of the file
 * means a change of these texts and needs his confirmation.
 *
 * @author Radek Beran
 */
class ProductPageTest :
    StringSpec({
        beforeTest {
            clearMocks(articleService, productService, faqService, userAccessService)
            every { articleService.findBySlugPublic(any()) } returns null
            every { articleService.findBySlugPublic("kniha") } returns article
            every { productService.findBySlug(any()) } returns null
            every { productService.findBySlug("kniha") } returns paidProduct
            every { faqService.findByEntity(FaqEntityType.PRODUCT, "p1") } returns emptyList()
            every { userAccessService.saveUserAccess(any(), any()) } returns mockk(relaxed = true)
        }

        "page of a paid product that is not for sale keeps all words" {
            visibleWords(showProduct().contentAsString) shouldBe expectedWords(NOT_FOR_SALE)
        }

        "page of a paid product for sale has the purchase button instead of the notice" {
            every { productService.findBySlug("kniha") } returns paidProduct.copy(availableForSale = true)

            val html = showProduct().contentAsString

            visibleWords(html) shouldBe expectedWords("Koupit e-book >>")
            html shouldContain "<a href=\"/produkt/kniha/objednavka\" class=\"btn-purchase\">"
            html shouldContain "\"availability\": \"https://schema.org/InStock\""
        }

        "questions from the database replace the default ones, also in data for search engines" {
            every { faqService.findByEntity(FaqEntityType.PRODUCT, "p1") } returns
                listOf(FaqEntry(AssetAttributes.EMPTY, FaqEntityType.PRODUCT, "p1", "Is it a PDF?", "Yes, it is."))

            val html = showProduct().contentAsString

            visibleWords(html) shouldContain "\"Is it a PDF?\"\nYes, it is."
            visibleWords(html) shouldNotContain "Ale co když si najdu tyto informace zdarma jinde?"
            html shouldContain "\"@type\": \"FAQPage\""
            html shouldContain "\"name\": \"Is it a PDF?\""
        }

        "head of the page describes the product" {
            val html = showProduct().contentAsString

            html shouldContain "<title>Kniha o spánku | Example</title>"
            html shouldContain "<meta name=\"description\" content=\"Podtitul knihy\" />"
            html shouldContain "<meta name=\"keywords\" content=\"spánek\"/>"
            html shouldContain "<link rel=\"canonical\" href=\"http://localhost/produkt/kniha\" />"
            html shouldContain "\"image\": \"http://localhost/media/kniha.webp\""
            html shouldContain "\"price\": \"490.00\""
            html shouldContain "\"merchantReturnDays\": 30"
            html shouldContain "\"availability\": \"https://schema.org/OutOfStock\""
            html shouldContain "\"@type\": \"BreadcrumbList\""
            html shouldNotContain "\"@type\": \"FAQPage\""
        }

        "page of a free product shows the body of the article" {
            every { productService.findBySlug("kniha") } returns paidProduct.copy(priceRegular = Price.ZERO)

            val html = showProduct().contentAsString

            visibleWords(html) shouldBe "Článek o knize\nText článku"
            html shouldContain "<p>Text <b>článku</b></p>"
        }

        "display of the page is recorded as an access to its article" {
            showProduct().status shouldBe 200

            verify(exactly = 1) { userAccessService.saveUserAccess(EntityKey("Article", "a1"), any()) }
        }

        "product without a public article and an unknown product are not found" {
            every { articleService.findBySlugPublic("kniha") } returns null

            showProduct().status shouldBe 404
            showProduct("neznamy").status shouldBe 404
            verify(exactly = 0) { userAccessService.saveUserAccess(any(), any()) }
        }
    }) {
    @Configuration
    @EnableWebMvc
    @Import(FreeMarkerTestConfiguration::class, LocaleConfig::class)
    open class TestConfig {
        @Bean
        open fun controller() = ProductPageController(
            components,
            productService,
            ProductPageService(articleService, faqService, localisationRepository),
            mockk()
        )
    }

    companion object {
        private const val NOT_FOR_SALE =
            "Připravuji pro Vás nový e-book. Už brzy. Prozatím děkuji za strpení. Máte se na co těšit!"
        private const val PURCHASE_PLACEHOLDER = "{purchase}"

        private val paidProduct = Product.Empty.copy(
            common = AssetAttributes.EMPTY.copy(id = "p1"),
            slug = "kniha",
            title = "Kniha o spánku",
            subtitle = "Podtitul knihy",
            image = "/media/kniha.webp",
            priceRegular = Price(BigDecimal("490"), "CZK")
        )
        private val article = Article.Empty.copy(
            common = AssetAttributes.EMPTY.copy(id = "a1"),
            slug = "kniha",
            title = "Článek o knize",
            perex = "Perex",
            body = "<p>Text <b>článku</b></p>",
            keywords = "spánek",
            showOnBlog = false
        )

        private val articleService = mockk<ArticleService>()
        private val productService = mockk<ProductService>()
        private val faqService = mockk<FaqService>()
        private val userAccessService = mockk<UserAccessService>()
        private val localisationRepository = mockk<LocalisationRepository> {
            val entries = FreeMarkerTestConfiguration.defaultLocalisations() +
                mapOf("website.name" to "Example", "website.title" to "Example - articles about sleep")
            every { getEntries() } returns entries
            every { getLoadedEntries() } returns entries
        }
        private val components = ControllerComponents(
            mockk { every { getLoggedUser(any()) } returns null },
            userAccessService,
            localisationRepository,
            mockk { every { findByKey(any()) } returns null },
            mockk(),
            mockk { every { findCategories() } returns emptyList() }
        )

        private val mockMvc: MockMvc by lazy {
            val context = AnnotationConfigWebApplicationContext().apply {
                servletContext = MockServletContext()
                register(TestConfig::class.java)
                refresh()
            }
            MockMvcBuilders
                .webAppContextSetup(context)
                .addFilters<DefaultMockMvcBuilder>(ContentSecurityPolicyServletFilter())
                .build()
        }

        private fun showProduct(slug: String = "kniha"): MockHttpServletResponse = mockMvc
            .perform(get("/produkt/$slug").requestAttr("_csrf", DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "token")))
            .andReturn()
            .response
            .apply { characterEncoding = "UTF-8" }

        private fun expectedWords(purchase: String): String =
            requireNotNull(ProductPageTest::class.java.getResource("/products/sales-page-words.txt"))
                .readText()
                .trim()
                .replace(PURCHASE_PLACEHOLDER, purchase)

        private val INVISIBLE = Regex("<!--.*?-->|<(script|style|svg)\\b.*?</\\1>", RegexOption.DOT_MATCHES_ALL)
        private val IMAGE = Regex("<img\\b[^>]*?\\balt=\"([^\"]*)\"[^>]*>")
        private val BLOCK_END = Regex("</(h[1-6]|p|li|a|button|div|section)>")

        /** Words of the main part of the page, each block element on its own line, images as [alternative text]. */
        private fun visibleWords(html: String): String {
            val main = html.substringAfter("<main").substringAfter(">").substringBefore("</main>")
            val text = main
                .replace(INVISIBLE, " ")
                .replace(Regex("\\s+"), " ")
                .replace(IMAGE, "\n[$1]\n")
                .replace(BLOCK_END, "\n")
                .replace(Regex("<[^>]+>"), "")
            return HtmlUtils
                .htmlUnescape(text)
                .lines()
                .map { it.replace('\u00a0', ' ').trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
        }
    }
}
