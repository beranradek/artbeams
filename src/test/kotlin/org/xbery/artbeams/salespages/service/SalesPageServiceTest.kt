package org.xbery.artbeams.salespages.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.mockk
import org.xbery.artbeams.blocks.service.BlockParser
import org.xbery.artbeams.blocks.service.BlockRenderer
import org.xbery.artbeams.blocks.service.BlockTypeRegistry
import org.xbery.artbeams.blocks.service.GeneralBlockTypes
import org.xbery.artbeams.blocks.service.StrictMarkdown
import org.xbery.artbeams.faq.service.FaqService
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.salespages.domain.OfferState
import org.xbery.artbeams.salespages.domain.ReleaseNotification
import org.xbery.artbeams.testimonials.service.TestimonialService
import java.math.BigDecimal

/**
 * @author Radek Beran
 */
class SalesPageServiceTest :
    StringSpec({
        val testimonialService = mockk<TestimonialService> { every { findPublished(any()) } returns emptyList() }
        val parser = BlockParser(BlockTypeRegistry(listOf(GeneralBlockTypes(), SalesBlockTypes())))
        val service = SalesPageService(
            parser,
            BlockRenderer(StrictMarkdown()),
            testimonialService,
            mockk<FaqService> { every { findByEntity(any(), any()) } returns emptyList() }
        )
        val product = Product.Empty.copy(title = "Kniha <A>", priceRegular = Price(BigDecimal("1490.0000"), "CZK"), availableForSale = true)

        fun types(text: String, product: Product, hasFaqs: Boolean = true) = service.createPage(product, text, hasFaqs).sections.map { it.type }

        "sections alternate their background, shown sections only" {
            val page = service.createPage(
                product,
                "::: hero\n# A\n:::\n::: faq\n:::\nText\n\n::: band\n:::\n::: cta\n:::\n::: text tone=\"white\"\nA\n:::\n::: text\nB\n:::",
                hasFaqs = false
            )

            page.sections.map { it.type to it.tone } shouldContainExactly
                listOf("hero" to "white", "text" to "tint", "band" to null, "cta" to "white", "text" to "white", "text" to "tint")
        }

        "data of the product are escaped in HTML and plain in the button" {
            val page = service.createPage(
                product,
                "::: offer button=\"{{ productTitle }} za {{price}}\"\n:::\n{{productTitle}} {{price}} {{returnDays}} {{x}}",
                false
            )

            page.sections
                .single()
                .html
                .trim()
                .replace('\u00a0', ' ') shouldBe "<p>Kniha &lt;A&gt; 1 490 Kč 30 {{x}}</p>"
            page.offer.button?.replace('\u00a0', ' ') shouldBe "Kniha <A> za 1 490 Kč"
        }

        "price has decimal places only when it needs them" {
            fun price(amount: String) = Price(BigDecimal(amount), "CZK").formatShort().replace('\u00a0', ' ')

            listOf("490", "490.0000", "490.5", "0").map { price(it) } shouldContainExactly listOf("490 Kč", "490 Kč", "490,50 Kč", "0 Kč")
        }

        "sections without their data or without a sense for the state are left out" {
            val text = "::: testimonials\n:::\n::: faq\n:::\n::: guarantee\nA\n:::\n::: price\n:::\n::: cta\n:::"

            types(text, product) shouldContainExactly listOf("faq", "guarantee", "price", "cta")
            types(text, product.copy(returnPeriodDays = null), hasFaqs = false) shouldContainExactly listOf("price", "cta")
            types(text, product.copy(availableForSale = false)) shouldContainExactly listOf("faq", "guarantee")
            types("$text\n::: offer\nBrzy\n:::", product.copy(availableForSale = false)) shouldContainExactly listOf("faq", "guarantee", "cta")
            types(text, product.copy(priceRegular = Price.ZERO)) shouldContainExactly listOf("faq", "price", "cta")
        }

        "form of a free product is on the page once" {
            val free = product.copy(priceRegular = Price.ZERO)

            service.createPage(free, "::: hero\n# A\n:::\n::: cta\n:::\nA\n\n::: cta\n:::", false).let {
                it.offer.state shouldBe OfferState.FREE
                it.formSection shouldBe 3
            }
            service.createPage(free, "::: hero\n# A\n:::", false).formSection shouldBe 0
            service.createPage(free, "Text", false).formSection shouldBe null
            service.createPage(product, "::: cta\n:::", false).formSection shouldBe null
        }

        "form for the release is only before the sale, with its texts and a mailing group" {
            val offerBlock = "::: offer notifyButton=\"Dejte vědět\" notifyDone=\"Děkuji za {{productTitle}}\"\nBrzy\n:::"
            val text = "$offerBlock\n::: hero\n# A\n:::\n::: cta\n:::"
            val comingSoon = product.copy(availableForSale = false, waitlistMailingGroupId = "123")

            service.createPage(comingSoon, text, false).let {
                it.offer.notification shouldBe ReleaseNotification("123", "Dejte vědět", "Děkuji za Kniha <A>")
                it.offer.notice shouldContain "Brzy"
                it.formSection shouldBe 1
            }
            service.findOffer(comingSoon, text).notification?.mailingGroupId shouldBe "123"
            service
                .createPage(comingSoon, text.replace(Regex(" notifyDone=\"[^\"]*\""), ""), false)
                .offer.notification
                ?.done shouldBe "Děkuji. Poslal jsem vám e-mail. Klikněte prosím na odkaz v něm."

            listOf(
                comingSoon.copy(waitlistMailingGroupId = null) to text,
                comingSoon.copy(waitlistMailingGroupId = " ") to text,
                comingSoon.copy(availableForSale = true) to text,
                comingSoon.copy(priceRegular = Price.ZERO) to text,
                comingSoon to "::: offer\nBrzy\n:::\n::: cta\n:::",
                comingSoon to "Text"
            ).forEach { (other, otherText) -> service.findOffer(other, otherText).notification shouldBe null }
            service.createPage(comingSoon.copy(waitlistMailingGroupId = null), text, false).formSection shouldBe null
        }

        "author is told about a form without a mailing group" {
            val document = parser.parse("Text\n\n::: offer notifyButton=\"Dejte vědět\"\n:::")

            service.findMissingData(product, document).single().let {
                it.line shouldBe 3
                it.message shouldContain "no waitlist mailing group"
            }
            service.findMissingData(product.copy(waitlistMailingGroupId = "123"), document).shouldBeEmpty()
        }

        "data of the product work in texts of parameters" {
            service
                .createPage(product, "::: price note=\"{{returnDays}} dní <b>\"\n:::", false)
                .sections
                .single()
                .parameters shouldBe mapOf("note" to "30 dní <b>")
        }

        "price is in the button only when the product is for sale" {
            val text = "::: offer buttonPrice=\"true\"\n**Brzy**\n:::"

            service.createPage(product, text, false).offer.isPriceInButton shouldBe true
            service.createPage(product.copy(availableForSale = false), text, false).offer.let {
                it.isPriceInButton shouldBe false
                it.notice shouldContain "<strong>Brzy</strong>"
            }
            service.createPage(product, text, false, OfferState.COMING_SOON).offer.state shouldBe OfferState.COMING_SOON
        }

        "stored HTML has all texts without data of the product and without the notice" {
            val html = service.toSimpleHtml("::: offer\nBrzy\n:::\n::: hero\n# A {{price}}\n### Box *x*\nB\n:::\n<b>C</b>")

            html.replace("\n", "") shouldBe "<h1>A {{price}}</h1><h3>Box <em>x</em></h3><p>B</p><p>&lt;b&gt;C&lt;/b&gt;</p>"
        }

        "text with mistakes is shown" {
            types("::: wrong\nA\n::: hero layout=\"x\" image=\"https://a.cz/a.png\"\n# B", product) shouldContainExactly listOf("text", "hero")
            service
                .createPage(product, "::: hero layout=\"x\"\n# B", false)
                .sections
                .single()
                .parameters shouldBe emptyMap()
        }
    })
