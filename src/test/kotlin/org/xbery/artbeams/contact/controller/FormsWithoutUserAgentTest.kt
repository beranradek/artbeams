package org.xbery.artbeams.contact.controller

import io.kotest.core.spec.style.StringSpec
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.mock.web.MockHttpServletRequest
import org.xbery.artbeams.comments.controller.CommentController
import org.xbery.artbeams.comments.service.CommentService
import org.xbery.artbeams.common.antispam.recaptcha.domain.RecaptchaResult
import org.xbery.artbeams.common.antispam.recaptcha.service.RecaptchaService
import org.xbery.artbeams.contact.service.ContactService

/** A message of a visitor is accepted also from a client that does not send the User-Agent header. */
class FormsWithoutUserAgentTest :
    StringSpec({
        val recaptcha = mockk<RecaptchaService> { every { verifyRecaptcha(any()) } returns RecaptchaResult(true, 1.0) }

        fun request(vararg fields: Pair<String, String>) = MockHttpServletRequest("POST", "/").apply {
            fields.forEach { (name, value) -> addParameter(name, value) }
        }

        "contact form" {
            val service = mockk<ContactService>(relaxed = true)

            ContactController(mockk(relaxed = true), service, recaptcha).contactRequest(
                request("contact-email" to "jana@example.com", "contact-name" to "Jana", "contact-message" to "Dobrý den")
            )

            verify(exactly = 1) { service.sendContactRequest(any(), any(), "", any()) }
        }

        "comment" {
            val service = mockk<CommentService>(relaxed = true)

            CommentController(service, recaptcha, mockk(relaxed = true)).save(
                request("comment-entityId" to "a1", "comment-email" to "jana@example.com", "comment-userName" to "Jana", "comment-comment" to "Děkuji")
            )

            verify(exactly = 1) { service.saveComment(any(), any(), "", any()) }
        }
    })
