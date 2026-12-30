package org.xbery.artbeams.salespages.controller

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.hamcrest.Matchers.startsWith
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.ui.freemarker.FreeMarkerTemplateUtils
import org.springframework.web.client.RestTemplate
import org.springframework.web.servlet.ModelAndView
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
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.salespages.service.ReleaseNotificationResult
import org.xbery.artbeams.salespages.service.ReleaseNotificationService
import org.xbery.artbeams.salespages.service.SalesBlockTypes
import org.xbery.artbeams.salespages.service.SalesPageService
import java.math.BigDecimal

/**
 * Form for a message about the release and the confirmation of the address, with the real templates.
 * @author Radek Beran
 */
class ReleaseNotificationControllerTest :
    StringSpec({
        val context = AnnotationConfigApplicationContext(FreeMarkerTestConfiguration::class.java)
        afterSpec { context.close() }

        val comingSoon = Product.Empty.copy(slug = "kniha", priceRegular = Price(BigDecimal("490"), "CZK"), waitlistMailingGroupId = "123")
        val text = "::: offer notifyButton=\"Dejte mi vědět\" notifyDone=\"Děkuji. Ozvu se.\"\n## Brzy\n:::"

        fun state(page: Any) = (page as ModelAndView).model["state"]

        fun render(page: Any): String = FreeMarkerTemplateUtils.processTemplateIntoString(
            context.getBean(freemarker.template.Configuration::class.java).getTemplate((page as ModelAndView).viewName + ".ftl"),
            page.model + mapOf(
                "xlat" to FreeMarkerTestConfiguration.defaultLocalisations(),
                "_csrf" to mapOf("parameterName" to "_csrf", "token" to "csrf"),
                "_cspNonce" to "nonce"
            )
        )

        class Fixture(
            product: Product = comingSoon,
            editor: String = "blocks",
            isHuman: Boolean = true,
            texts: Map<String, String> = emptyMap(),
            recaptchaService: RecaptchaService = mockk {
                every { verifyRecaptcha(any()) } returns mockk {
                    every { success } returns isHuman
                    every { score } returns 0.5
                }
            }
        ) {
            val service = mockk<ReleaseNotificationService> {
                every { request(any(), any(), any()) } returns true
                every { isValid(any(), any()) } answers { secondArg<String>() == "good" }
                every { confirm(any(), any(), any(), any()) } answers {
                    if (secondArg<String>() == "good") ReleaseNotificationResult.DONE else ReleaseNotificationResult.INVALID
                }
            }
            val controller = ReleaseNotificationController(
                mockk<ProductService> {
                    every { findBySlug("kniha") } returns product
                    every { requireBySlug("kniha") } returns product
                },
                mockk<ArticleService> {
                    every { findBySlugPublic("kniha") } returns Article.Empty.copy(slug = "kniha", editor = editor, bodyEdited = text)
                },
                SalesPageService(
                    BlockParser(BlockTypeRegistry(listOf(GeneralBlockTypes(), SalesBlockTypes()))),
                    BlockRenderer(StrictMarkdown()),
                    mockk(),
                    mockk()
                ),
                recaptchaService,
                service,
                mockk<ControllerComponents>(relaxed = true) {
                    every { freemarkerConfig } returns context.getBean(freemarker.template.Configuration::class.java)
                    every { localisationRepository.getEntries() } returns FreeMarkerTestConfiguration.defaultLocalisations() + texts
                }
            )

            fun send(email: String, captchaToken: String? = null): Map<*, *> {
                val request = MockHttpServletRequest("POST", "/produkt/kniha/upozornit").apply {
                    addParameter("releaseNotification-email", email)
                    captchaToken?.let { addParameter("g-recaptcha-response", it) }
                }
                val response = controller.subscribe(request, "kniha") as ResponseEntity<*>
                return ObjectMappers.DEFAULT_MAPPER.readValue(response.body as String, Map::class.java)
            }

            fun open(token: String) = controller.showConfirmation(confirmationRequest("GET"), "kniha", token)

            fun confirm(token: String) = controller.confirm(confirmationRequest("POST"), "kniha", token)

            fun verifySent(count: Int) = verify(exactly = count) { service.request(any(), "ctenar@example.com", any()) }

            fun verifyConfirmed(count: Int) = verify(exactly = count) { service.confirm(any(), "good", "123", any()) }

            private fun confirmationRequest(method: String) = MockHttpServletRequest(method, "/produkt/kniha/upozornit/potvrdit")
        }

        "e-mail is requested and the visitor sees only the final message" {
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

        "captcha token is verified by Google, a request without a valid one is refused" {
            val restTemplate = RestTemplate()
            val google = MockRestServiceServer.bindTo(restTemplate).ignoreExpectOrder(true).build()
            listOf(
                "wrong" to """{"success": false, "error-codes": ["invalid-input-response"]}""",
                "refused" to """{"success": false, "score": 0.9}""",
                "good" to """{"success": true, "score": 0.9, "action": "submit"}"""
            ).forEach { (token, answer) ->
                google
                    .expect(requestTo(startsWith("https://www.google.com/recaptcha/api/siteverify")))
                    .andExpect(queryParam("secret", "key"))
                    .andExpect(queryParam("response", token))
                    .andRespond(withSuccess(answer, MediaType.APPLICATION_JSON))
            }
            val fixture = Fixture(recaptchaService = RecaptchaService(mockk { every { getSecretKey() } returns "key" }, restTemplate))

            listOf(null, "wrong", "refused").forEach { token ->
                fixture.send("ctenar@example.com", token)["htmlContent"] as String shouldContain "captcha.invalid"
            }
            fixture.verifySent(0)
            fixture.send("ctenar@example.com", "good")["htmlContent"] as String shouldContain "Děkuji. Ozvu se."
            fixture.verifySent(1)
            google.verify()
        }

        "failure and too many requests are told to the visitor" {
            val fixture = Fixture()
            every { fixture.service.request(any(), any(), any()) } throws IllegalStateException("down") andThen false

            repeat(2) {
                val html = fixture.send("ctenar@example.com")["htmlContent"] as String
                html shouldContain "form-processing.error"
                html shouldContain "value=\"ctenar@example.com\""
            }
        }

        "own consent stays under the form also after a mistake" {
            val html = Fixture(texts = mapOf("release-notification.consent" to "<p>Jen e-mail</p>")).send("ctenar@")["htmlContent"] as String

            html shouldContain "is-invalid"
            html shouldContain "<p>Jen e-mail</p>"
            html shouldNotContain "Stisknutím tlačítka"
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
                it.open("good") shouldBe "redirect:/produkt/kniha"
                it.confirm("good") shouldBe "redirect:/produkt/kniha"
                it.verifyConfirmed(0)
            }
        }

        "opened link only shows a button, the button confirms the address" {
            val fixture = Fixture()

            fixture.open("good").let {
                state(it) shouldBe "QUESTION"
                val html = render(it)
                html shouldContain "action=\"/produkt/kniha/upozornit/potvrdit\" method=\"post\""
                html shouldContain "name=\"token\" value=\"good\""
                html shouldContain "name=\"_csrf\" value=\"csrf\""
            }
            fixture.verifyConfirmed(0)

            fixture.confirm("good").let {
                state(it) shouldBe "DONE"
                render(it) shouldNotContain "<form"
            }
            fixture.verifyConfirmed(1)
        }

        "wrong link shows a neutral page without the form" {
            val fixture = Fixture()

            listOf(fixture.open("\"><b>"), fixture.confirm("\"><b>"), fixture.open("")).forEach {
                state(it) shouldBe "INVALID"
                render(it).let { html ->
                    html shouldContain "Odkaz už neplatí."
                    html shouldNotContain "<form"
                    html shouldNotContain "<b>"
                }
            }
        }

        "address that cannot get e-mails is explained without the button" {
            val fixture = Fixture()
            every { fixture.service.confirm(any(), any(), any(), any()) } returns ReleaseNotificationResult.REFUSED

            fixture.confirm("good").let {
                state(it) shouldBe "REFUSED"
                val html = render(it)
                html shouldContain "bohužel nemohu psát"
                html shouldContain "href=\"/produkt/kniha\""
                html shouldNotContain "<form"
            }
        }

        "failure of the mailing service leaves the button on the page" {
            val fixture = Fixture()
            every { fixture.service.confirm(any(), any(), any(), any()) } throws IllegalStateException("down")

            fixture.confirm("good").let {
                state(it) shouldBe "FAILED"
                render(it) shouldContain "<button type=\"submit\""
            }
        }
    })
