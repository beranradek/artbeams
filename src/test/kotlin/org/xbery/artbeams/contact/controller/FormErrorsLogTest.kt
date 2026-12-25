package org.xbery.artbeams.contact.controller

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.client.HttpClientErrorException
import org.xbery.artbeams.common.antispam.recaptcha.domain.RecaptchaResult
import org.xbery.artbeams.common.antispam.recaptcha.service.RecaptchaService
import org.xbery.artbeams.common.captureErrors
import org.xbery.artbeams.contact.service.ContactService
import org.xbery.artbeams.mailing.api.MailingApi
import org.xbery.artbeams.news.controller.NewsSubscriptionController
import org.xbery.artbeams.news.service.NewsSubscriptionService
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.web.FreeProductController
import kotlin.reflect.KClass

/** Data of the sender and raw errors must not get to the log when a public form cannot be processed. */
class FormErrorsLogTest :
    StringSpec({
        val failure = IllegalStateException("Refused jana@example.com\n  Detail: Failing row contains (1, Jana Nova, +420777123456)")
        val recaptcha = mockk<RecaptchaService> { every { verifyRecaptcha(any()) } returns RecaptchaResult(true, 1.0) }

        fun request(form: String) = MockHttpServletRequest("POST", "/").apply {
            addHeader("User-Agent", "Browser")
            mapOf("email" to "jana@example.com", "name" to "Jana Nova", "phone" to "+420 777 123 456", "message" to "Secret message")
                .forEach { (name, value) -> addParameter("$form-$name", value) }
        }

        fun shouldLogOnlyMasked(loggerOf: KClass<*>, expected: String, action: () -> Any) {
            // Reason: rendering of the answer needs the whole application, the log is written before it.
            val log = captureErrors(loggerOf) { runCatching { action() } }.single()

            log.throwableProxy shouldBe null
            log.formattedMessage shouldContain expected
            log.formattedMessage shouldContain "IllegalStateException: Refused j***@example.com"
            listOf("jana", "Jana", "777", "Secret").forEach { log.formattedMessage shouldNotContain it }
        }

        "contact form" {
            val service = mockk<ContactService> { every { sendContactRequest(any(), any(), any(), any()) } throws failure }
            val controller = ContactController(mockk(relaxed = true), service, recaptcha)

            shouldLogOnlyMasked(ContactController::class, "Error while sending contact request") { controller.contactRequest(request("contact")) }
        }

        "form for a free product" {
            val api = mockk<MailingApi> { every { resubscribeToGroup(any(), any(), any(), any()) } throws failure }
            val product = mockk<Product> { every { confirmationMailingGroupId } returns "g1" }
            val controller = FreeProductController(
                controllerComponents = mockk(relaxed = true),
                articleService = mockk(),
                productService = mockk { every { findBySlug("kniha") } returns product },
                userSubscriptionService = mockk(),
                userService = mockk(),
                consentService = mockk(),
                orderService = mockk(),
                productDownloadService = mockk(),
                userProductService = mockk(),
                mediaRepository = mockk(),
                mailSender = mockk(),
                mailingApi = api,
                recaptchaService = recaptcha,
                faqService = mockk(),
                systemEventLogService = mockk()
            )

            shouldLogOnlyMasked(FreeProductController::class, "Error while subscribing user to product kniha") {
                controller.subscribe(request(FreeProductController.subscriptionFormDef.name), "kniha")
            }
        }

        "confirmation of news subscription refused by the mailing service" {
            val body = "{\"name\": \"Jana Nova\", \"ip\": \"192.0.2.7\"}".toByteArray()
            val service = mockk<NewsSubscriptionService> {
                every { confirmSubscription(any(), any()) } throws
                    HttpClientErrorException.create(HttpStatus.UNPROCESSABLE_CONTENT, "Refused", HttpHeaders(), body, null)
            }
            val controller = NewsSubscriptionController(mockk(relaxed = true), service, mockk(), recaptcha)
            val request = MockHttpServletRequest().apply { addParameter("email", "jana@example.com") }

            val log = captureErrors(NewsSubscriptionController::class) { controller.confirmSubscription(request) }.single()

            log.throwableProxy shouldBe null
            log.formattedMessage shouldContain "External service returned HTTP 422"
            log.formattedMessage shouldContain "NewsSubscriptionController.confirmSubscription"
            listOf("jana", "Jana", "192.0.2.7").forEach { log.formattedMessage shouldNotContain it }
        }

        "news subscription form" {
            val service = mockk<NewsSubscriptionService> { every { subscribeToNewsletter(any(), any()) } throws failure }
            val controller = NewsSubscriptionController(mockk(relaxed = true), service, mockk(), recaptcha)
            val form = NewsSubscriptionController.subscriptionFormDef.name

            shouldLogOnlyMasked(NewsSubscriptionController::class, "Error while processing news subscription") { controller.subscribe(request(form)) }
        }
    })
