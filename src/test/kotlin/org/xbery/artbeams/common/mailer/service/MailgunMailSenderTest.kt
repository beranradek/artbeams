package org.xbery.artbeams.common.mailer.service

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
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
import org.slf4j.LoggerFactory
import org.xbery.artbeams.common.mailer.config.MailgunMailerConfig

class MailgunMailSenderTest :
    StringSpec({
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
            val config = mockk<MailgunMailerConfig> {
                every { getFrom() } returns "owner@example.com"
                every { getReplyTo() } returns "owner@example.com"
                every { getDomain() } returns "example.com"
                every { getApiBaseUrl() } returns "https://mail.example"
            }
            val sender = MailgunMailSender(config, api, mockk(relaxed = true))
            val appender = ListAppender<ILoggingEvent>().apply { start() }
            val logger = LoggerFactory.getLogger(MailgunMailSender::class.java) as Logger
            logger.addAppender(appender)

            shouldThrow<FeignException> { sender.sendMailWithHtml("jana@example.com", "Subject", "<p>1</p>") }
            logger.detachAppender(appender)

            val error = appender.list.single { it.level.toString() == "ERROR" }
            error.formattedMessage shouldContain "Mailgun returned HTTP 500"
            error.formattedMessage shouldNotContain "rejected"
            error.formattedMessage shouldNotContain "jana@"
            error.formattedMessage shouldNotContain "abcdef0123456789"
            error.throwableProxy shouldBe null
        }
    })
