package org.xbery.artbeams.contact.controller

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import org.springframework.mock.web.MockHttpServletRequest
import org.xbery.artbeams.common.antispam.recaptcha.domain.RecaptchaResult
import org.xbery.artbeams.common.antispam.recaptcha.service.RecaptchaService
import org.xbery.artbeams.common.captureErrors
import org.xbery.artbeams.contact.service.ContactService
import org.xbery.artbeams.news.controller.NewsSubscriptionController
import org.xbery.artbeams.news.service.NewsSubscriptionService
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
            log.formattedMessage shouldContain "$expected: IllegalStateException: Refused j***@example.com"
            listOf("jana", "Jana", "777", "Secret").forEach { log.formattedMessage shouldNotContain it }
        }

        "contact form" {
            val service = mockk<ContactService> { every { sendContactRequest(any(), any(), any(), any()) } throws failure }
            val controller = ContactController(mockk(relaxed = true), service, recaptcha)

            shouldLogOnlyMasked(ContactController::class, "Error while sending contact request") { controller.contactRequest(request("contact")) }
        }

        "news subscription form" {
            val service = mockk<NewsSubscriptionService> { every { subscribeToNewsletter(any(), any()) } throws failure }
            val controller = NewsSubscriptionController(mockk(relaxed = true), service, mockk(), recaptcha)
            val form = NewsSubscriptionController.subscriptionFormDef.name

            shouldLogOnlyMasked(NewsSubscriptionController::class, "Error while processing news subscription") { controller.subscribe(request(form)) }
        }
    })
