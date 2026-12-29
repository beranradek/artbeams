package org.xbery.artbeams.salespages.controller

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.http.ResponseEntity
import org.springframework.mock.web.MockHttpServletRequest
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.blocks.service.BlockParser
import org.xbery.artbeams.blocks.service.BlockRenderer
import org.xbery.artbeams.blocks.service.BlockTypeRegistry
import org.xbery.artbeams.blocks.service.GeneralBlockTypes
import org.xbery.artbeams.blocks.service.StrictMarkdown
import org.xbery.artbeams.common.antispam.recaptcha.service.RecaptchaService
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.freemarker.FreeMarkerTestConfiguration
import org.xbery.artbeams.common.json.ObjectMappers
import org.xbery.artbeams.mailing.api.MailingApi
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.salespages.service.SalesBlockTypes
import org.xbery.artbeams.salespages.service.SalesPageService
import java.math.BigDecimal

/**
 * Form for a message about the release, with the real template.
 * @author Radek Beran
 */
class ReleaseNotificationControllerTest :
    StringSpec({
        val context = AnnotationConfigApplicationContext(FreeMarkerTestConfiguration::class.java)
        afterSpec { context.close() }

        val comingSoon = Product.Empty.copy(slug = "kniha", priceRegular = Price(BigDecimal("490"), "CZK"), waitlistMailingGroupId = "123")
        val text = "::: offer notifyButton=\"Dejte mi vědět\" notifyDone=\"Děkuji. Ozvu se.\"\n## Brzy\n:::"

        class Fixture(
            product: Product = comingSoon,
            editor: String = "blocks",
            isHuman: Boolean = true
        ) {
            val mailingApi = mockk<MailingApi> { every { subscribeToGroup(any(), any(), any(), any()) } returns mockk() }
            val controller = ReleaseNotificationController(
                mockk<ProductService> { every { findBySlug("kniha") } returns product },
                mockk<ArticleService> {
                    every { findBySlugPublic("kniha") } returns Article.Empty.copy(slug = "kniha", editor = editor, bodyEdited = text)
                },
                SalesPageService(
                    BlockParser(BlockTypeRegistry(listOf(GeneralBlockTypes(), SalesBlockTypes()))),
                    BlockRenderer(StrictMarkdown()),
                    mockk(),
                    mockk()
                ),
                mockk<RecaptchaService> {
                    every { verifyRecaptcha(any()) } returns mockk {
                        every { success } returns isHuman
                        every { score } returns 0.5
                    }
                },
                mailingApi,
                mockk<ControllerComponents>(relaxed = true) {
                    every { freemarkerConfig } returns context.getBean(freemarker.template.Configuration::class.java)
                    every { localisationRepository.getEntries() } returns FreeMarkerTestConfiguration.defaultLocalisations()
                }
            )

            fun send(email: String): Map<*, *> {
                val request = MockHttpServletRequest("POST", "/produkt/kniha/upozornit").apply {
                    addParameter("releaseNotification-email", email)
                }
                val response = controller.subscribe(request, "kniha") as ResponseEntity<*>
                return ObjectMappers.DEFAULT_MAPPER.readValue(response.body as String, Map::class.java)
            }

            fun verifySent(count: Int) = verify(exactly = count) { mailingApi.subscribeToGroup("ctenar@example.com", null, "123", any()) }
        }

        "address is added to the mailing group and the visitor sees only the final message" {
            val fixture = Fixture()
            val html = fixture.send("ctenar@example.com")["htmlContent"] as String

            fixture.verifySent(1)
            html shouldContain "Děkuji. Ozvu se."
            html shouldNotContain "<button"
        }

        "wrong address and a robot get the form again" {
            Fixture().let {
                val html = it.send("ctenar@")["htmlContent"] as String
                html shouldContain "is-invalid"
                html shouldContain "value=\"ctenar@\""
                html shouldContain "Dejte mi vědět"
                it.verifySent(0)
            }
            Fixture().let {
                it.send("")["htmlContent"] as String shouldContain "is-invalid"
                it.verifySent(0)
            }
            Fixture(isHuman = false).let {
                it.send("ctenar@example.com")["htmlContent"] as String shouldContain "captcha.invalid"
                it.verifySent(0)
            }
        }

        "failure of the mailing service is told to the visitor" {
            val fixture = Fixture()
            every { fixture.mailingApi.subscribeToGroup(any(), any(), any(), any()) } throws IllegalStateException("down")

            val html = fixture.send("ctenar@example.com")["htmlContent"] as String

            html shouldContain "form-processing.error"
            html shouldContain "value=\"ctenar@example.com\""
        }

        "page without the form accepts no address" {
            listOf(
                Fixture(comingSoon.copy(availableForSale = true)),
                Fixture(comingSoon.copy(waitlistMailingGroupId = null)),
                Fixture(comingSoon.copy(priceRegular = Price.ZERO)),
                Fixture(editor = "markdown")
            ).forEach {
                it.send("ctenar@example.com")["redirectUri"] shouldBe "/produkt/kniha"
                it.verifySent(0)
            }
        }
    })
