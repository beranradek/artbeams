package org.xbery.artbeams.salespages.controller

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.ui.freemarker.FreeMarkerTemplateUtils
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.util.HtmlUtils
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.blocks.service.BlockParser
import org.xbery.artbeams.blocks.service.BlockRenderer
import org.xbery.artbeams.blocks.service.BlockTypeRegistry
import org.xbery.artbeams.blocks.service.GeneralBlockTypes
import org.xbery.artbeams.blocks.service.StrictMarkdown
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.freemarker.FreeMarkerTestConfiguration
import org.xbery.artbeams.faq.domain.FaqEntityType
import org.xbery.artbeams.faq.domain.FaqEntry
import org.xbery.artbeams.faq.service.FaqService
import org.xbery.artbeams.localisation.repository.LocalisationRepository
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.controller.ProductPageController
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductPageService
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.salespages.service.SalesBlockTypes
import org.xbery.artbeams.salespages.service.SalesPageService
import org.xbery.artbeams.testimonials.domain.Testimonial
import org.xbery.artbeams.testimonials.service.TestimonialService
import java.io.File
import java.math.BigDecimal

/**
 * Page of a product made of blocks, rendered by the real templates.
 * @author Radek Beran
 */
class SalesPageTest :
    StringSpec({
        val context = AnnotationConfigApplicationContext(FreeMarkerTestConfiguration::class.java)
        val freeMarker = context.getBean(freemarker.template.Configuration::class.java).apply { outputEncoding = "UTF-8" }
        afterSpec { context.close() }

        val xlat = FreeMarkerTestConfiguration.defaultLocalisations() + mapOf("website.name" to "Example", "author.name" to "Radek Beran")
        val product = Product.Empty.copy(
            common = AssetAttributes.EMPTY.copy(id = "p1"),
            slug = "kniha",
            title = "Kniha o spánku",
            image = "/media/kniha.webp",
            priceRegular = Price(BigDecimal("490"), "CZK")
        )
        val currentWords = checkNotNull(javaClass.getResource("/products/sales-page-words.txt")).readText().lines().filter { it.isNotBlank() }

        fun section(from: String, to: String) = currentWords.subList(currentWords.indexOf(from) + 1, currentWords.indexOf(to))

        fun String.withoutQuotes() = removePrefix("\"").removeSuffix("\"")

        val currentFaqs = section("Nejčastější dotazy", "Proč vám mohu pomoci?").chunked(2).map { (question, answer) ->
            FaqEntry(AssetAttributes.EMPTY, FaqEntityType.PRODUCT, "p1", question.withoutQuotes(), answer)
        }
        val currentTestimonials = section("Co říkají naši čtenáři", "Nejčastější dotazy").chunked(3).map { (_, name, text) ->
            Testimonial(AssetAttributes.EMPTY, "p1", name, text.withoutQuotes(), "/static/images/testimonial.jpg", true, 0)
        }

        fun show(text: String, product: Product, faqs: List<FaqEntry> = currentFaqs, texts: Map<String, String> = emptyMap()): String {
            val article = Article.Empty.copy(slug = "kniha", title = "Kniha", editor = "blocks", bodyEdited = text, showOnBlog = true)
            val localisations = mockk<LocalisationRepository> { every { getEntries() } returns xlat }
            val controller = ProductPageController(
                mockk<ControllerComponents>(relaxed = true),
                mockk<ProductService> { every { findBySlug("kniha") } returns product },
                ProductPageService(
                    mockk<ArticleService> { every { findBySlugPublic("kniha") } returns article },
                    mockk<FaqService> { every { findByEntity(any(), any()) } returns faqs },
                    localisations
                ),
                SalesPageService(
                    BlockParser(BlockTypeRegistry(listOf(GeneralBlockTypes(), SalesBlockTypes()))),
                    BlockRenderer(StrictMarkdown()),
                    mockk<TestimonialService> { every { findPublished("p1") } returns currentTestimonials },
                    mockk()
                )
            )
            val page = controller.productDetail(MockHttpServletRequest(), "kniha") as ModelAndView
            val model = page.model + mapOf(
                "_csrf" to mapOf("parameterName" to "_csrf", "token" to "csrf-token", "headerName" to "X-CSRF"),
                "_cspNonce" to "n",
                "_url" to "http://localhost/produkt/kniha",
                "_urlBase" to "http://localhost",
                "_loggedUser" to null,
                "xlat" to xlat + texts
            )
            return FreeMarkerTemplateUtils.processTemplateIntoString(freeMarker.getTemplate("${page.viewName}.ftl"), model)
        }

        fun main(html: String) = html.substringAfter("<main").substringAfter(">").substringBefore("</main>")

        fun words(html: String): List<String> = HtmlUtils
            .htmlUnescape(
                main(html)
                    .replace(Regex("<!--.*?-->|<(script|style|svg)\\b.*?</\\1>", RegexOption.DOT_MATCHES_ALL), " ")
                    .replace(Regex("\\s+"), " ")
                    .replace(Regex("</(h[1-6]|p|li|a|span|div|section|figcaption)>"), "\n")
                    .replace(Regex("<[^>]+>"), "")
            ).lines()
            .map { it.replace('\u00a0', ' ').trim() }
            .filter { it.isNotEmpty() }

        val sleepPage = checkNotNull(javaClass.getResource("/salespages/sleep-ebook.md")).readText()

        "prepared text of the sleep page has the same words as the current page" {
            val notice = "Připravuji pro Vás nový e-book. Už brzy. Prozatím děkuji za strpení. Máte se na co těšit!"
            // The questions had quotation marks from the old template, they are not in the data.
            val quotedQuestions = currentFaqs.map { "\"${it.question}\"" }
            val expected = currentWords
                .filterNot { it.startsWith("[") }
                .map { it.replace("{purchase}", notice) }
                .map { if (it in quotedQuestions) it.withoutQuotes() else it }

            // The name of the author is under the photo, which is now before the heading.
            val name = "Radek Beran"
            val heading = expected.indexOf("Proč vám mohu pomoci?")
            expected[heading + 1] shouldBe name
            words(show(sleepPage, product)) shouldBe (expected.take(heading) + name + expected[heading] + expected.drop(heading + 2))
        }

        "main heading is the promise and the inline style is never used" {
            val html = main(show(sleepPage, product))

            Regex("<h1>(.*?)</h1>").findAll(html).map { it.groupValues[1] }.toList() shouldBe
                listOf("Zbavte se nekvalitního spánku a získejte zpět svou vitalitu!")
            html shouldNotContain "style=\""
            html shouldNotContain "blog-main"
        }

        "icons used in texts are on the page" {
            val html = show(sleepPage, product)
            Regex("href=\"#(icon-[^\"]+)\"")
                .findAll(main(html))
                .map { it.groupValues[1] }
                .filter { "id=\"$it\"" !in html }
                .toList()
                .shouldBeEmpty()
        }

        "purchase button has the price" {
            val page = "::: offer button=\"Koupit <b>\" buttonPrice=\"true\"\n:::\n::: hero\n# A\n\n### Cena\nBonus\n:::\n::: cta\n:::"
            val html = show(page, product.copy(availableForSale = true))

            html shouldContain "href=\"/produkt/kniha/objednavka\""
            words(html) shouldBe listOf("Kniha o spánku", "A", "Cena", "490 Kč", "Bonus", "Koupit <b>", "490 Kč", "Koupit <b>")
            words(show(page, product)) shouldBe listOf("Kniha o spánku", "A")
        }

        "free product has one form" {
            val html = main(show("::: hero\n# A\n:::\n::: cta\n:::", product.copy(priceRegular = Price.ZERO)))

            html.split("id=\"formular\"").size shouldBe 2
            html shouldContain "<a href=\"#formular\""
        }

        "page before the sale has one form for a message about the release" {
            val page = "::: offer notifyButton=\"Dejte mi vědět\"\n## Brzy\n:::\n::: hero\n# A\n:::\n::: cta\n:::"
            val html = main(show(page, product.copy(waitlistMailingGroupId = "123")))

            html.split("action=\"/produkt/kniha/upozornit\"").size shouldBe 2
            html shouldContain "<a href=\"#formular\" class=\"b-button\"><span>Dejte mi vědět</span></a>"
            html shouldContain "name=\"releaseNotification-email\""
            html shouldContain "name=\"_csrf\" value=\"csrf-token\""
            html shouldContain "Stisknutím tlačítka souhlasíte se zasláním zprávy o vydání e-booku a dalších novinek"
            html shouldNotContain "b-notice"
            html shouldNotContain "123"

            val withoutGroup = main(show(page, product))
            withoutGroup shouldNotContain "upozornit"
            withoutGroup shouldContain "b-notice"
        }

        "line above the heading and the note under the price button are escaped" {
            val page = "::: hero eyebrow=\"E-book · <b>\"\n# A\n:::\n::: price note=\"Platba · {{returnDays}} dní\"\n:::"

            words(show(page, product.copy(availableForSale = true))) shouldBe
                listOf("E-book · <b>", "A", "Koupit", "490 Kč", "Koupit", "Platba · 30 dní")
        }

        "six sample pages are in three columns" {
            val pages = (1..6).joinToString("\n") { "![Strana $it](/media/p$it.webp)" }
            val html = main(show("::: images layout=\"pages\"\n$pages\n:::", product))

            html shouldContain "b-images__list--6"
            html shouldContain "sizes=\"(min-width: 768px) 400px, 50vw\""
        }

        "band with a fixed photo takes the original on a large screen" {
            val html = main(show("::: band image=\"/media/b.webp\" effect=\"fixed\"\n## A\n:::", product))

            html shouldContain "b-band--fixed"
            html shouldContain "srcset=\"/media/b.webp\""
            html shouldContain "/media/b.webp?size=800 800w"
            main(show("::: band image=\"/media/b.webp\"\n## A\n:::", product)) shouldNotContain "<picture"
        }

        "photo from media is loaded in the size that is needed" {
            val html = main(show("::: hero layout=\"background\"\n# A\n:::\n::: images\n![B](/media/b.webp#left \"T {{price}}\")\n:::", product))

            html shouldContain "/media/kniha.webp?size=800 800w"
            html shouldContain "src=\"/media/b.webp\""
            html shouldContain "<figcaption>T 490"
        }

        "page of a document opens in the full size, an ordinary photo has no link" {
            val images = "::: images layout=\"pages\"\n![Strana 11](/media/strana.webp)\n:::"

            main(show(images, product)).let {
                it shouldContain "data-gallery=\"pages\""
                it shouldContain "<a href=\"/media/strana.webp?size=1200\" target=\"_blank\" rel=\"noopener\"><img"
            }
            main(show(images.replace("pages", "row"), product)) shouldNotContain "<a href=\"/media/strana.webp"
            main(show(images.replace("pages\"", "pages\" gallery=\"false\""), product)) shouldNotContain "<a href=\"/media/strana.webp"
        }

        "photos can have a large view and a heading above them" {
            val html = main(
                show("::: images gallery=\"true\"\n## Ukázka <b>\n\nText\n\n![A](/static/images/a.jpg)\n![B](/media/b.webp?size=800)\n:::", product)
            )

            html shouldContain "data-gallery=\"photos\""
            html shouldContain "<a href=\"/static/images/a.jpg\""
            html shouldContain "<a href=\"/media/b.webp?size=1200\""
            html.split("<img").size shouldBe 3
            words(html.let { "<main>$it</main>" }) shouldBe listOf("Ukázka <b>", "Text")
        }

        "testimonials are in a carousel, all of them are in the page" {
            val html = main(show("::: testimonials\n## Hodnocení\n:::", product))

            html shouldContain "data-carousel=\"15\""
            currentTestimonials.forEach { html shouldContain HtmlUtils.htmlEscape(it.authorName, "UTF-8") }
            html.split("class=\"b-testimonial\"").size shouldBe currentTestimonials.size + 1
            html shouldContain "b-carousel--2"
            main(show("::: testimonials perPage=\"1\"\n:::", product)) shouldContain "b-carousel--1"

            main(show("::: testimonials interval=\"20\" limit=\"2\"\n:::", product)).let {
                it shouldContain "data-carousel=\"20\""
                it.split("class=\"b-testimonial\"").size shouldBe 3
            }
            listOf("layout=\"grid\"", "limit=\"1\"").forEach {
                main(show("::: testimonials $it\n:::", product)) shouldNotContain "data-carousel"
            }
        }

        "small facts are under the button in the hero, without the hero on their place" {
            val facts = "::: facts layout=\"hero\"\n### 67 stran\n### PDF {icon=check}\n### {{returnDays}} dní\n:::"
            val withHero = main(show("$facts\n::: hero\n# A\n:::\nText", product.copy(availableForSale = true)))

            words("<main>$withHero</main>") shouldBe listOf("Kniha o spánku", "A", "Koupit", "67 stran", "PDF", "30 dní", "Text")
            withHero.split("<section").size shouldBe 3
            withHero shouldContain "#icon-check"

            main(show(facts.replace("\"hero\"", "\"inline\"") + "\n::: hero\n# A\n:::", product)) shouldContain "b-small-facts-section"
            main(show("Text\n$facts", product)).let {
                words("<main>$it</main>") shouldBe listOf("Text", "67 stran", "PDF", "30 dní")
                it shouldContain "b-small-facts-section"
            }
        }

        "form before the sale can have its own consent" {
            val page = "::: offer notifyButton=\"Dejte mi vědět\"\n## Brzy\n:::\n::: cta\n:::"
            val html =
                main(show(page, product.copy(waitlistMailingGroupId = "123"), texts = mapOf("release-notification.consent" to "<p>Jen e-mail</p>")))

            html shouldContain "<div class=\"b-form__consent\"><p>Jen e-mail</p></div>"
            html shouldNotContain "Stisknutím tlačítka"
        }

        "questions have no added quotation marks" {
            val question = currentFaqs.first().question
            main(show("::: faq\n:::", product)) shouldContain "<summary><span>${HtmlUtils.htmlEscape(question, "UTF-8")}</span>"
        }

        "questions are in data for search engines only when visitors see them" {
            show("::: faq\n:::", product) shouldContain "\"@type\": \"FAQPage\""
            show("Text", product) shouldNotContain "\"@type\": \"FAQPage\""
        }

        "every block has its look" {
            val html = main(show(File("src/test/resources/salespages/all-blocks.md").readText(), product.copy(availableForSale = true)))

            (GeneralBlockTypes().types + SalesBlockTypes().types)
                .map { it.name }
                .minus("offer")
                .filter { "b-type-$it" !in html }
                .shouldBeEmpty()
        }
    })
