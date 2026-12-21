package org.xbery.artbeams.emailworkflows.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.web.WebLinkBuilder
import org.xbery.artbeams.consents.domain.ConsentType
import org.xbery.artbeams.consents.service.ConsentService
import org.xbery.artbeams.emailtemplates.domain.EmailTemplate
import org.xbery.artbeams.emailtemplates.service.EmailTemplateMailer
import org.xbery.artbeams.emailtemplates.service.RenderedEmail
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowConsentBasis
import org.xbery.artbeams.emailworkflows.domain.PendingEmailWorkflowDelivery
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowDeliveryRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

class EmailWorkflowDeliveryServiceTest :
    StringSpec({
        val token = "TOKEN0123456789abcdefghijABCDEFGHIJ0123456"
        val unsubscribeUrl = "https://www.example.test/email-serie/odhlaseni/$token"
        val prague = ZoneId.of("Europe/Prague")

        class Fixture(
            val now: Instant = Instant.EPOCH,
            bodyHtml: String = "<p>Ahoj {{firstName}}</p>"
        ) {
            val repository = mockk<EmailWorkflowDeliveryRepository>(relaxed = true)
            val consents = mockk<ConsentService>()
            val linkBuilder = mockk<WebLinkBuilder>()
            val template = EmailTemplate(AssetAttributes.EMPTY, "welcome", "Vítejte {{firstName}}", bodyHtml, false)
            val mailer = mockk<EmailTemplateMailer>(relaxed = true)
            val service = EmailWorkflowDeliveryService(repository, mailer, consents, linkBuilder, Clock.fixed(now, ZoneOffset.UTC))

            init {
                every { consents.hasValidConsent("radek@example.test", ConsentType.NEWS) } returns true
                every { linkBuilder.buildWebLink("/email-serie/odhlaseni/$token", emptyMap()) } returns unsubscribeUrl
                every { mailer.requireTemplate("welcome") } returns template
                every { mailer.render(template, any(), any()) } answers { callOriginalRender(template, secondArg(), thirdArg()) }
            }

            fun delivery(
                email: String? = "radek@example.test",
                login: String = "radek@example.test",
                attempts: Int = 1,
                sendTime: LocalTime? = null,
                zone: ZoneId? = null,
                basis: EmailWorkflowConsentBasis = EmailWorkflowConsentBasis.NEWS
            ) = PendingEmailWorkflowDelivery(
                "delivery-1",
                email,
                login,
                "welcome",
                "Radek",
                "Beran",
                "Spánek",
                attempts,
                token,
                sendTime,
                zone,
                basis
            ).also { every { repository.claimDue(now, any(), 20) } returns listOf(it) }
        }

        "sends a claimed delivery with variables, unsubscribe link and one-click headers" {
            val f = Fixture()
            f.delivery()
            val variables = slot<Map<String, String>>()
            val email = slot<RenderedEmail>()
            every { f.mailer.render(f.template, capture(variables), any()) } answers {
                callOriginalRender(f.template, secondArg(), thirdArg())
            }

            f.service.deliverDue()

            variables.captured shouldBe mapOf(
                "firstName" to "Radek",
                "lastName" to "Beran",
                "fullName" to "Radek Beran",
                "email" to "radek@example.test",
                "productTitle" to "Spánek",
                "unsubscribeUrl" to unsubscribeUrl
            )
            verify {
                f.mailer.send(
                    "radek@example.test",
                    capture(email),
                    mapOf("List-Unsubscribe" to "<$unsubscribeUrl>", "List-Unsubscribe-Post" to "List-Unsubscribe=One-Click")
                )
            }
            email.captured.subject shouldBe "Vítejte Radek"
            email.captured.bodyHtml shouldContain "<p>Ahoj Radek</p>"
            email.captured.bodyHtml shouldContain "href=\"$unsubscribeUrl\""
            verify { f.repository.markSent("delivery-1", Instant.EPOCH) }
        }

        "does not add a footer when the template places the unsubscribe link itself" {
            val f = Fixture(bodyHtml = "<p>Ahoj</p><a href=\"{{unsubscribeUrl}}\">Odhlásit</a>")
            f.delivery()
            val email = slot<RenderedEmail>()

            f.service.deliverDue()

            verify { f.mailer.send(any(), capture(email), any()) }
            email.captured.bodyHtml shouldBe "<p>Ahoj</p><a href=\"$unsubscribeUrl\">Odhlásit</a>"
        }

        "sends a fixed time delivery within its send window" {
            val now = Instant.parse("2026-12-21T09:30:00Z") // 10:30 CET
            val f = Fixture(now)
            f.delivery(sendTime = LocalTime.of(9, 0), zone = prague)

            f.service.deliverDue()

            verify { f.repository.markSent("delivery-1", now) }
        }

        "fixed time delivery without a stored zone uses the default zone and does not fail the batch" {
            val now = Instant.parse("2026-12-21T09:30:00Z") // 10:30 CET
            val f = Fixture(now)
            f.delivery(sendTime = LocalTime.of(9, 0), zone = null)

            f.service.deliverDue()

            verify { f.repository.markSent("delivery-1", now) }
        }

        "moves a late fixed time delivery to the next day instead of sending it at night" {
            val now = Instant.parse("2026-12-21T22:30:00Z") // 23:30 CET
            val f = Fixture(now)
            f.delivery(sendTime = LocalTime.of(9, 0), zone = prague)

            f.service.deliverDue()

            verify { f.repository.reschedule("delivery-1", Instant.parse("2026-12-22T08:00:00Z")) }
            verify(exactly = 0) { f.mailer.send(any(), any<RenderedEmail>(), any()) }
            verify(exactly = 0) { f.repository.markSent(any(), any()) }
        }

        "reschedules a failed send with a bounded retry delay" {
            val f = Fixture()
            f.delivery(attempts = 3)
            every { f.mailer.send(any(), any<RenderedEmail>(), any()) } throws IllegalStateException("Mailgun unavailable")

            f.service.deliverDue()

            verify { f.repository.markFailed("delivery-1", Instant.parse("1970-01-01T00:04:00Z"), "Mailgun unavailable") }
            verify(exactly = 0) { f.repository.markSent(any(), any()) }
        }

        "cancels a delivery after the last failed attempt" {
            val f = Fixture()
            f.delivery(attempts = 10)
            every { f.mailer.send(any(), any<RenderedEmail>(), any()) } throws IllegalStateException("Mailgun unavailable")

            f.service.deliverDue()

            verify { f.repository.cancel("delivery-1", Instant.EPOCH, "Delivery failed after 10 attempts: Mailgun unavailable") }
        }

        "sends to the login when the e-mail column of the user is empty" {
            val f = Fixture()
            f.delivery(email = "")

            f.service.deliverDue()

            verify { f.mailer.send("radek@example.test", any<RenderedEmail>(), any()) }
        }

        "cancels a delivery whose recipient has no e-mail address" {
            val f = Fixture()
            every { f.consents.hasValidConsent("admin", ConsentType.NEWS) } returns true
            f.delivery(email = null, login = "admin")

            f.service.deliverDue()

            verify { f.repository.cancel("delivery-1", Instant.EPOCH, "Recipient has no e-mail address") }
            verify(exactly = 0) { f.mailer.send(any(), any<RenderedEmail>(), any()) }
        }

        "sends a purchase based delivery without NEWS consent" {
            val f = Fixture()
            f.delivery(basis = EmailWorkflowConsentBasis.PURCHASE)
            every { f.consents.hasValidConsent(any(), any()) } returns false

            f.service.deliverDue()

            verify { f.repository.markSent("delivery-1", Instant.EPOCH) }
            verify(exactly = 0) { f.consents.hasValidConsent(any(), any()) }
        }

        "cancels a delivery after the recipient revokes NEWS consent" {
            val f = Fixture()
            f.delivery()
            every { f.consents.hasValidConsent("radek@example.test", ConsentType.NEWS) } returns false

            f.service.deliverDue()

            verify { f.repository.cancel("delivery-1", Instant.EPOCH, "Recipient has no valid NEWS consent") }
            verify(exactly = 0) { f.mailer.send(any(), any<RenderedEmail>(), any()) }
        }
    })

/** Uses the real renderer, so the test checks the final subject and HTML body. */
private fun callOriginalRender(template: EmailTemplate, variables: Map<String, String>, bodyHtmlSource: String): RenderedEmail =
    EmailTemplateMailer(mockk(), mockk()).render(template, variables, bodyHtmlSource)
