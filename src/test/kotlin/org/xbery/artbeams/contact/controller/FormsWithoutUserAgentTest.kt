package org.xbery.artbeams.contact.controller

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.http.ResponseEntity
import org.springframework.mock.web.MockHttpServletRequest
import org.xbery.artbeams.comments.controller.CommentController
import org.xbery.artbeams.comments.service.CommentService
import org.xbery.artbeams.common.antispam.recaptcha.domain.RecaptchaResult
import org.xbery.artbeams.common.antispam.recaptcha.service.RecaptchaService
import org.xbery.artbeams.contact.service.ContactService

/** A message of a visitor is accepted also from a client that does not send the User-Agent and Referer headers. */
class FormsWithoutUserAgentTest :
    StringSpec({
        val recaptcha = mockk<RecaptchaService> { every { verifyRecaptcha(any()) } returns RecaptchaResult(true, 1.0) }
        val contactService = mockk<ContactService>(relaxed = true)
        val commentService = mockk<CommentService>(relaxed = true)

        fun sendContact(headers: Map<String, String> = emptyMap()) =
            ContactController(mockk(relaxed = true), contactService, recaptcha).contactRequest(request("contact", "message", headers))

        fun sendComment(headers: Map<String, String> = emptyMap()) =
            CommentController(commentService, recaptcha, mockk(relaxed = true)).save(request("comment", "comment", headers))

        "contact form" {
            sendContact().shouldRedirectTo("/")

            verify(exactly = 1) { contactService.sendContactRequest(any(), any(), "", any()) }
        }

        "comment" {
            sendComment().shouldRedirectTo("/")

            verify(exactly = 1) { commentService.saveComment(any(), any(), "", any()) }
        }

        "headers of a browser are used, the long identification is shortened to the size of the database column" {
            sendComment(mapOf("User-Agent" to "a".repeat(250), "Referer" to "/clanek")).shouldRedirectTo("/clanek")

            verify(exactly = 1) { commentService.saveComment(any(), any(), "a".repeat(200), any()) }
        }
    }) {
    companion object {
        private fun request(form: String, textField: String, headers: Map<String, String>) = MockHttpServletRequest("POST", "/").apply {
            mapOf("id" to "0", "entityId" to "a1", "email" to "jana@example.com", "name" to "Jana", "userName" to "Jana", textField to "Děkuji")
                .forEach { (name, value) -> addParameter("$form-$name", value) }
            headers.forEach { (name, value) -> addHeader(name, value) }
        }

        private fun Any.shouldRedirectTo(url: String) {
            val response = shouldBeInstanceOf<ResponseEntity<String>>()
            response.statusCode.value() shouldBe 200
            response.body.orEmpty() shouldContain "\"redirectUri\" : \"$url\""
        }
    }
}
