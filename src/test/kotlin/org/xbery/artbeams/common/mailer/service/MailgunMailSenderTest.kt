package org.xbery.artbeams.common.mailer.service

import com.mailgun.api.v3.MailgunMessagesApi
import com.mailgun.model.message.Message
import feign.FeignException
import feign.Request
import feign.Response
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import org.xbery.artbeams.common.captureErrors
import org.xbery.artbeams.common.mailer.config.MailgunMailerConfig

class MailgunMailSenderTest :
    StringSpec({
        val config = mockk<MailgunMailerConfig> {
            every { getFrom() } returns "owner@example.com"
            every { getReplyTo() } returns "owner@example.com"
            every { getDomain() } returns "example.com"
            every { getApiBaseUrl() } returns "https://mail.example"
        }

        "log of a failure contains no customer address or token from the response" {
            val request = Request.create(Request.HttpMethod.POST, "https://mail.example", emptyMap(), null, Charsets.UTF_8, null)
            val response = Response
                .builder()
                .status(500)
                .request(request)
                .headers(emptyMap())
                .body("rejected jana@example.com token=abcdef0123456789abcdef0123456789", Charsets.UTF_8)
                .build()
            val api = mockk<MailgunMessagesApi> {
                every { sendMessage(any(), any<Message>()) } throws FeignException.errorStatus("sendMessage", response)
            }
            val sender = MailgunMailSender(config, api, mockk(relaxed = true))

            val log = captureErrors(MailgunMailSender::class) {
                shouldThrow<FeignException> { sender.sendMailWithHtml("jana@example.com", "Subject", "<p>1</p>") }
            }

            val error = log.single()
            error.formattedMessage shouldContain "Mailgun returned HTTP 500"
            error.formattedMessage shouldNotContain "rejected"
            error.formattedMessage shouldNotContain "jana@"
            error.formattedMessage shouldNotContain "abcdef0123456789"
            error.throwableProxy shouldBe null
        }

        "line breaks in a subject, for example from the name of a visitor, are not sent" {
            val messages = mutableListOf<Message>()
            val api = mockk<MailgunMessagesApi> { every { sendMessage(any(), capture(messages)) } returns mockk() }
            val sender = MailgunMailSender(config, api, mockk(relaxed = true))
            val subject = "Jana\r\nBcc:other@example.com, váš e-book\u2028je tu"

            sender.sendMailWithText("jana@example.com", subject, "Text\nsecond line")
            sender.sendMailWithHtml("jana@example.com", subject, "<p>1</p>\n<p>2</p>")

            messages.map { it.subject } shouldBe List(2) { "Jana Bcc:other@example.com, váš e-book je tu" }
            messages.first().text shouldBe "Text\nsecond line"
            messages.last().html shouldBe "<p>1</p>\n<p>2</p>"
        }
    })
