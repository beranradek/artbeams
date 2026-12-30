package org.xbery.artbeams.admin.notification

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.springframework.web.util.HtmlUtils
import org.xbery.artbeams.comments.domain.Comment
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.mailer.service.MailgunMailSender
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.emailworkflows.domain.FailedEmailSeriesDeliveries
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.OrderItem
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.repository.ProductRepository
import org.xbery.artbeams.users.repository.UserRepository
import java.time.LocalDate

class AdminNotificationServiceTest :
    StringSpec({
        val day = LocalDate.of(2026, 12, 2)
        val failures = listOf(
            FailedEmailSeriesDeliveries("Kniha <b>", null, null, "Database error", 1),
            FailedEmailSeriesDeliveries("Kniha <b>", "Tipy", "first", "Mailgun returned HTTP 500", 2)
        )

        class Fixture(
            adminEmail: String? = "owner@example.com"
        ) {
            val mailSender = mockk<MailgunMailSender>(relaxed = true)
            val appConfig = mockk<AppConfig> {
                every { findConfig("admin.notification.email") } returns adminEmail
                every { findConfig("web.baseUrl") } returns "https://www.example.com"
            }
            val users = mockk<UserRepository> { every { findById(any()) } returns null }
            val products = mockk<ProductRepository>()
            val service = AdminNotificationService(mailSender, appConfig, users, products)
        }

        fun order(vararg productIds: String): Order = Order(
            common = AssetAttributes.EMPTY,
            orderNumber = "123",
            state = OrderState.CONFIRMED,
            items = productIds.map { OrderItem(AssetAttributes.EMPTY, "order", it, 1, Price.ZERO, null) }
        )

        "new order notification shows escaped product names and looks up repeated products once" {
            val f = Fixture()
            every { f.products.findById("book") } returns Product.Empty.copy(title = "Kniha <span> & další")
            val body = slot<String>()

            f.service.sendNewOrderNotification(order("book", "book"))

            verify(exactly = 1) { f.products.findById("book") }
            verify(exactly = 1) { f.mailSender.sendMailWithHtml("owner@example.com", any(), capture(body), any(), any()) }
            body.captured shouldContain HtmlUtils.htmlEscape("Kniha <span> & další")
            body.captured shouldNotContain "Kniha <span>"
        }

        "new order notification falls back to product ID when the product is missing" {
            val f = Fixture()
            every { f.products.findById("missing") } returns null
            val body = slot<String>()

            f.service.sendNewOrderNotification(order("missing"))

            verify(exactly = 1) { f.mailSender.sendMailWithHtml("owner@example.com", any(), capture(body), any(), any()) }
            body.captured shouldContain "Produkt ID: missing"
        }

        "new order notification is still sent if a product lookup fails" {
            val f = Fixture()
            every { f.products.findById("unavailable") } throws IllegalStateException("database unavailable")
            val body = slot<String>()

            f.service.sendNewOrderNotification(order("unavailable"))

            verify(exactly = 1) { f.mailSender.sendMailWithHtml("owner@example.com", any(), capture(body), any(), any()) }
            body.captured shouldContain "Produkt ID: unavailable"
        }

        "spam notification escapes HTML in all values of the visitor" {
            val f = Fixture()
            val body = slot<String>()
            val spam = Comment.EMPTY.copy(
                comment = "<a href=\"https://evil.example.com\">Log in</a>\nsecond line",
                userName = "<script>alert(1)</script>",
                email = "\"<b>x</b>\"@example.com",
                ip = "<i>192.0.2.1</i>"
            )

            f.service.sendSpamDetectedNotification(spam)

            verify(exactly = 1) { f.mailSender.sendMailWithHtml("owner@example.com", any(), capture(body), any(), any()) }
            listOf("<a href=\"https://evil", "<script>", "<b>x", "<i>").forEach { body.captured shouldNotContain it }
            body.captured shouldContain "&lt;a href=&quot;https://evil.example.com&quot;&gt;Log in&lt;/a&gt;\nsecond line"
            body.captured shouldContain "&lt;script&gt;alert(1)&lt;/script&gt;"
            body.captured shouldContain "&quot;&lt;b&gt;x&lt;/b&gt;&quot;@example.com"
            body.captured shouldContain "&lt;i&gt;192.0.2.1&lt;/i&gt;"
        }

        "summary of failed e-mails contains the day, total and one escaped row for each reason" {
            val f = Fixture()
            val body = slot<String>()

            f.service.sendEmailSeriesFailureSummary(day, failures)

            verify(exactly = 1) {
                f.mailSender.sendMailWithHtml("owner@example.com", "Neodeslané e-maily ze sérií, 2. 12. 2026", capture(body), any(), any())
            }
            body.captured shouldContain "<strong>3</strong>"
            body.captured shouldContain HtmlUtils.htmlEscape("série se nespustila")
            body.captured shouldContain "Database error"
            body.captured shouldContain "Tipy"
            body.captured shouldContain "Mailgun returned HTTP 500"
            body.captured shouldContain "Kniha &lt;b&gt;"
            body.captured shouldNotContain "Kniha <b>"
            body.captured shouldContain "https://www.example.com/admin/system-events"
        }

        "failure of the summary is passed on, so that the queue repeats it" {
            val f = Fixture()
            every { f.mailSender.sendMailWithHtml(any(), any(), any(), any(), any()) } throws IllegalStateException("mail down")

            shouldThrow<IllegalStateException> { f.service.sendEmailSeriesFailureSummary(day, failures) }
        }

        "no summary is sent without an address of the administrator" {
            val f = Fixture(adminEmail = null)

            f.service.sendEmailSeriesFailureSummary(day, failures)

            verify(exactly = 0) { f.mailSender.sendMailWithHtml(any(), any(), any(), any(), any()) }
        }
    })
