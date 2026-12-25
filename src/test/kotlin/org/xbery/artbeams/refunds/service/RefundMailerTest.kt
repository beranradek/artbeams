package org.xbery.artbeams.refunds.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.captureErrors
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.emailtemplates.service.EmailTemplateMailer
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.users.domain.User
import org.xbery.artbeams.users.service.UserService
import java.time.Instant

class RefundMailerTest :
    StringSpec({
        val attrs = AssetAttributes("order-1", Instant.EPOCH, "user-1", Instant.EPOCH, "user-1")
        val order = Order(attrs, "2026001", OrderState.REFUNDED, emptyList())

        class Fixture {
            val userService = mockk<UserService>()
            val mailer = mockk<EmailTemplateMailer>(relaxed = true)
            val appConfig = mockk<AppConfig>()
            val refundMailer = RefundMailer(userService, mailer, appConfig)

            init {
                every { appConfig.findConfig("web.name") } returns "Vysněné zdraví"
                every { appConfig.findConfig("mailer.sender.name") } returns "Radek"
            }
        }

        "sends the refund template to the customer of the order" {
            val f = Fixture()
            every { f.userService.findById("user-1") } returns
                User(AssetAttributes.EMPTY, "jana@example.com", "", "Jana", "Nova", "jana@example.com", emptyList())

            f.refundMailer.sendOrderRefundedMail(order)

            verify {
                f.mailer.send(
                    "order-refunded",
                    "jana@example.com",
                    mapOf("orderNumber" to "2026001", "webName" to "Vysněné zdraví", "senderName" to "Radek")
                )
            }
        }

        "uses the login when the customer has no e-mail" {
            val f = Fixture()
            every { f.userService.findById("user-1") } returns
                User(AssetAttributes.EMPTY, "jana@example.com", "", "Jana", "Nova", null, emptyList())

            f.refundMailer.sendOrderRefundedMail(order)

            verify { f.mailer.send("order-refunded", "jana@example.com", any()) }
        }

        "a send failure does not propagate, the refund stays recorded" {
            val f = Fixture()
            every { f.userService.findById("user-1") } returns
                User(AssetAttributes.EMPTY, "jana@example.com", "", "Jana", "Nova", "jana@example.com", emptyList())
            every { f.mailer.send(any(), any<String>(), any()) } throws IllegalStateException("rejected jana@example.com")

            val log = captureErrors(RefundMailer::class) { f.refundMailer.sendOrderRefundedMail(order) }

            val error = log.single()
            error.formattedMessage shouldNotContain "jana@"
            error.throwableProxy shouldBe null
        }

        "a missing customer is logged and no e-mail is sent" {
            val f = Fixture()
            every { f.userService.findById("user-1") } returns null

            f.refundMailer.sendOrderRefundedMail(order)

            verify(exactly = 0) { f.mailer.send(any(), any<String>(), any()) }
        }
    })
