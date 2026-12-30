package org.xbery.artbeams.salespages.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.xbery.artbeams.common.authcode.repository.SqlAuthorizationCodeRepository
import org.xbery.artbeams.common.authcode.service.AuthorizationCodeGenerator
import org.xbery.artbeams.common.authcode.service.AuthorizationCodeValidator
import org.xbery.artbeams.common.mailer.service.TemplateMailer
import org.xbery.artbeams.common.persistence.MutableClock
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.emailtemplates.service.EmailTemplateMailer
import org.xbery.artbeams.emailtemplates.service.EmailTemplateRenderer
import org.xbery.artbeams.jooq.schema.tables.references.AUTH_CODE
import org.xbery.artbeams.jooq.schema.tables.references.EMAIL_TEMPLATES
import org.xbery.artbeams.mailing.api.MailingApi
import org.xbery.artbeams.products.domain.Product
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * Service with real codes in a real database.
 * @author Radek Beran
 */
@EnabledIf(DockerCondition::class)
class ReleaseNotificationServiceTest :
    StringSpec({
        val db = autoClose(TestDatabase())
        val product = Product.Empty.copy(common = Product.Empty.common.copy(id = UUID.randomUUID().toString()), slug = "kniha", title = "Kniha")
        val email = "ctenar@example.com"

        class Fixture {
            val tokens = mutableListOf<String>()
            val clock = MutableClock(Instant.now())
            val appConfig = mockk<AppConfig> {
                every { requireConfig(any()) } returns "0123456789abcdef"
                every { findConfig(any()) } returns "Web"
                every { findConfigOrDefault(Long::class, any(), any()) } answers { thirdArg() }
            }
            val repository = SqlAuthorizationCodeRepository(db.dsl)
            val mailer = mockk<EmailTemplateMailer>(relaxed = true)
            val mailingApi = mockk<MailingApi> { every { subscribeToGroup(any(), any(), any(), any()) } returns mockk() }
            val service = ReleaseNotificationService(
                AuthorizationCodeGenerator(repository, appConfig),
                AuthorizationCodeValidator(repository, appConfig),
                repository,
                mailer,
                mockk<TemplateMailer> {
                    every { buildWebLink("/produkt/kniha/upozornit/potvrdit", any()) } answers {
                        "https://web/" + secondArg<Map<String, String>>().values.single().also { tokens += it }
                    }
                },
                mailingApi,
                appConfig,
                clock
            )

            fun verifyMailed(count: Int, recipient: String = email) =
                verify(exactly = count) { mailer.send("release-notification-confirmation", recipient, any<Map<String, String>>()) }

            fun verifySubscribed(count: Int) = verify(exactly = count) { mailingApi.subscribeToGroup(any(), any(), any(), any()) }
        }

        beforeTest { db.dsl.deleteFrom(AUTH_CODE).execute() }

        "address goes to the mailing group only after the confirmation" {
            val f = Fixture()

            f.service.request(product, " Ctenar@Example.com ", "ip") shouldBe true
            f.verifyMailed(1)
            f.service.isValid(product, f.tokens.single()) shouldBe true
            f.verifySubscribed(0)

            f.service.confirm(product, f.tokens.single(), "123", "ip") shouldBe true
            verify(exactly = 1) { f.mailingApi.subscribeToGroup(email, null, "123", "ip") }
            f.service.confirm(product, f.tokens.single(), "123", "ip") shouldBe true
        }

        "wrong, expired and foreign link confirms nothing" {
            val f = Fixture()
            f.service.request(product, email, "ip")
            val token = f.tokens.single()

            f.service.confirm(product, "", "123", "ip") shouldBe false
            f.service.confirm(product, "nonsense", "123", "ip") shouldBe false
            f.service.confirm(product.copy(common = product.common.copy(id = "other")), token, "123", "ip") shouldBe false
            db.dsl
                .update(AUTH_CODE)
                .set(AUTH_CODE.VALID_TO, Instant.now().minusSeconds(5))
                .execute()
            f.service.isValid(product, token) shouldBe false
            f.service.confirm(product, token, "123", "ip") shouldBe false
            f.verifySubscribed(0)
        }

        "one address gets 3 e-mails a day and the answer stays the same" {
            val f = Fixture()

            repeat(5) { f.service.request(product, email, "ip$it") shouldBe true }
            f.verifyMailed(3)
            f.service.request(product, "other@example.com", "ip") shouldBe true
            f.verifyMailed(1, "other@example.com")

            f.clock.now += Duration.ofHours(25)
            f.service.request(product, email, "ip") shouldBe true
            f.verifyMailed(4)
        }

        "too many requests from one IP address are refused" {
            val f = Fixture()

            repeat(20) { f.service.request(product, "a$it@example.com", "ip") shouldBe true }
            f.service.request(product, email, "ip") shouldBe false
            f.verifyMailed(0)
            f.service.request(product, email, "other ip") shouldBe true
        }

        "failure of an external service is not hidden" {
            val f = Fixture()
            every { f.mailer.send(any<String>(), any<String>(), any<Map<String, String>>()) } throws IllegalStateException("down")
            repeat(3) { shouldThrow<IllegalStateException> { f.service.request(product, email, "ip") } }

            // E-mails that were not sent are not in the limit.
            every { f.mailer.send(any<String>(), any<String>(), any<Map<String, String>>()) } returns Unit
            f.service.request(product, email, "ip") shouldBe true
            f.verifyMailed(4)

            every { f.mailingApi.subscribeToGroup(any(), any(), any(), any()) } throws IllegalStateException("down")
            shouldThrow<IllegalStateException> { f.service.confirm(product, f.tokens.last(), "123", "ip") }
        }

        "delivered e-mail template gets all its variables, texts are the same in a new installation" {
            val f = Fixture()
            val variables = slot<Map<String, String>>()
            every { f.mailer.send(any<String>(), any<String>(), capture(variables)) } returns Unit
            f.service.request(product.copy(title = "Kniha & text"), "a".repeat(242) + "@example.com", "ip") shouldBe true

            val migration = File("src/main/resources/db/migration/V13__release_notification_confirmation.sql").readText()
            db.dsl.execute(migration)
            val template = db.dsl.fetchSingle(EMAIL_TEMPLATES)
            val html = EmailTemplateRenderer.renderHtml(requireNotNull(template.bodyHtml), variables.captured)
            html shouldContain "href=\"https://web/${f.tokens.single()}\""
            html shouldContain "Kniha &amp; text"
            html shouldNotContain "{{"

            val newInstallation = File("src/main/resources/sql/insert_config.sql").readText() +
                File("src/main/resources/sql/insert_localisation.sql").readText()
            migration.lines().filter { it.startsWith("('") }.also { it.size shouldBe 6 }.forEach {
                newInstallation shouldContain it.removeSuffix(",")
            }
        }

        "only expired requests for release notification are deleted" {
            val f = Fixture()
            f.service.request(product, email, "ip")
            AuthorizationCodeGenerator(f.repository, f.appConfig).generateAuthorizationCode("password-recovery", "user")
            f.service.deleteExpiredRequests() shouldBe 0

            f.clock.now += Duration.ofDays(3)
            f.service.deleteExpiredRequests() shouldBe 1
            db.dsl
                .select(AUTH_CODE.PURPOSE)
                .from(AUTH_CODE)
                .fetch(AUTH_CODE.PURPOSE) shouldContainExactly listOf("password-recovery")
        }

        "purpose fits the column" {
            ReleaseNotificationService.purposeOf(product).length shouldBeLessThanOrEqual 60
        }
    })
