package org.xbery.artbeams.web

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith
import io.mockk.every
import io.mockk.mockk
import org.springframework.core.io.DefaultResourceLoader
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.categories.domain.Category
import org.xbery.artbeams.categories.service.CategoryService
import org.xbery.artbeams.localisation.repository.LocalisationRepository
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService
import java.math.BigDecimal
import javax.xml.parsers.DocumentBuilderFactory

class CrawlerFilesControllerTest :
    StringSpec({
        "robots.txt allows AI answers and does not block contact and legal pages" {
            val body = content("/robots.txt") { request, response -> controller.robots(request, response) }

            body shouldContain "Content-Signal: ai-train=yes, search=yes, ai-input=yes"
            Regex("(?m)^Disallow: (.*)$").findAll(body).map { it.groupValues[1] }.toList() shouldBe listOf("/WEB-INF/")
            body shouldContain "Sitemap: https://www.example.com/sitemap.xml"
        }

        "sitemap contains contact, author and legal pages, but no product without detail page" {
            val body = content("/sitemap.xml") { request, response -> controller.sitemap(request, response) }

            listOf("clanek", "kontakt", "muj-pribeh", "obchodni-podminky", "kategorie/spanek", "produkt/kniha").forEach {
                body shouldContain "<loc>https://www.example.com/$it</loc>"
            }
            body shouldNotContain "/produkt/bez-stranky"
            body shouldNotContain "/cookies"
        }

        "llms.txt has name, summary, disclaimer and lists of links to published content" {
            val body = content("/llms.txt") { request, response -> controller.llmsTxt(request, response) }

            body shouldStartWith "# Example\n\n> Summary of the website.\n\nInformational only, not medical care.\n"
            body shouldContain "\n## Články\n\n- [O \\[dobrém\\] spánku](https://www.example.com/clanek): První řádek druhý řádek\n"
            body shouldContain "- [Kniha](https://www.example.com/produkt/kniha): (připravuje se, zatím není v prodeji)\n"
            body shouldContain "- [Spánek](https://www.example.com/kategorie/spanek)"
            body shouldContain "- [Můj příběh](https://www.example.com/muj-pribeh)\n"
            body shouldContain "- [Kontakt](https://www.example.com/kontakt)\n"
            body shouldNotContain "Text článku"
        }

        "llms-full.txt contains also plain texts of articles" {
            val body = content("/llms-full.txt") { request, response -> controller.llmsTxt(request, response) }

            body shouldContain "### O [dobrém] spánku\n\nURL: https://www.example.com/clanek\n\nText článku.\n"
        }

        "feed shows the introduction of an article as plain text" {
            every { articleService.findLatest(50) } returns listOf(article.copy(perex = "1 < 2 ]]><b>x</b>", body = ""))
            val body = content("/feed.xml") { request, response -> controller.feed(request, response) }

            val document = DocumentBuilderFactory
                .newInstance()
                .newDocumentBuilder()
                .parse(body.byteInputStream())
            document.getElementsByTagName("b").length shouldBe 0
            document.getElementsByTagName("description").item(1).textContent shouldBe "1 < 2 ]]><b>x</b>"
            // Reason: readers show this element as HTML.
            document.getElementsByTagName("content:encoded").item(0).textContent shouldBe "1 &lt; 2 ]]&gt;&lt;b&gt;x&lt;/b&gt;"
        }
    }) {
    companion object {
        private val article = Article.Empty.copy(
            slug = "clanek",
            title = "O [dobrém] spánku",
            perex = "První řádek\ndruhý řádek",
            body = "<p>Text <strong>článku</strong>.</p>"
        )
        private val pages = listOf(
            article,
            Article.Empty.copy(slug = "muj-pribeh", title = "Můj příběh", perex = ""),
            Article.Empty.copy(slug = "obchodni-podminky", title = "Podmínky", perex = ""),
            Article.Empty.copy(slug = "kniha", title = "Kniha", perex = "")
        ).associateBy { it.slug }

        private val articleService = mockk<ArticleService> {
            every { findLatest(any()) } returns listOf(article)
            every { findBySlugPublic(any()) } answers { pages[firstArg()] }
        }
        private val productService = mockk<ProductService> {
            every { findProducts() } returns listOf("kniha", "bez-stranky").map {
                Product.Empty.copy(slug = it, title = "Kniha", priceRegular = Price(BigDecimal.TEN, "CZK"))
            }
        }
        private val categoryService = mockk<CategoryService> {
            every { findCategories() } returns listOf(Category.Empty.copy(slug = "spanek", title = "Spánek"))
        }
        private val localisationRepository = mockk<LocalisationRepository> {
            every { getEntries() } returns mapOf(
                "website.name" to "Example",
                "website.description" to "Summary of the website.",
                "website.disclaimer" to "Informational only,\n<b>not</b> medical care.",
                "terms-and-conditions.url" to "/obchodni-podminky",
                "cookies.url" to "/cookies"
            )
        }

        private val controller = PublicContentService(articleService, productService, localisationRepository).let { publicContent ->
            CrawlerFilesController(
                articleService,
                SitemapWriter(articleService, categoryService, publicContent),
                LlmsTxtGenerator(articleService, categoryService, productService, publicContent, localisationRepository),
                mockk { every { localisationRepository } returns this@Companion.localisationRepository },
                DefaultResourceLoader()
            )
        }

        private fun content(path: String, action: (MockHttpServletRequest, MockHttpServletResponse) -> Unit): String {
            val request = MockHttpServletRequest("GET", path).apply {
                scheme = "https"
                serverName = "www.example.com"
                serverPort = 443
            }
            val response = MockHttpServletResponse()
            action(request, response)
            return String(response.contentAsByteArray, Charsets.UTF_8)
        }
    }
}
