package org.xbery.artbeams.salespages.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotContain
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
import org.xbery.artbeams.consents.domain.ConsentType
import org.xbery.artbeams.consents.repository.ConsentRepository
import org.xbery.artbeams.consents.repository.mapper.ConsentMapper
import org.xbery.artbeams.consents.repository.mapper.ConsentUnmapper
import org.xbery.artbeams.consents.service.ConsentService
import org.xbery.artbeams.emailtemplates.repository.EmailTemplateRepository
import org.xbery.artbeams.emailtemplates.service.CommonEmailVariables
import org.xbery.artbeams.emailtemplates.service.EmailTemplateMailer
import org.xbery.artbeams.jooq.schema.tables.references.AUTH_CODE
import org.xbery.artbeams.jooq.schema.tables.references.CONSENTS
import org.xbery.artbeams.mailing.api.ConfirmedSubscriptionResult
import org.xbery.artbeams.mailing.api.MailingApi
import org.xbery.artbeams.products.domain.Product
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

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
            val mailingApi = mockk<MailingApi> {
                every { subscribeWithConfirmedConsent(any(), any(), any()) } returns ConfirmedSubscriptionResult.SUBSCRIBED
            }
            val consentService = db.transactional(ConsentService(ConsentRepository(db.dsl, ConsentMapper(), ConsentUnmapper())))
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
                consentService,
                clock
            )

            fun verifyMailed(count: Int, recipient: String = email) =
                verify(exactly = count) { mailer.send("release-notification-confirmation", recipient, any<Map<String, String>>()) }

            fun consents(login: String = email) = consentService.findValidConsents(login, ConsentType.NEWS)

            fun verifySubscribed(count: Int) = verify(exactly = count) { mailingApi.subscribeWithConfirmedConsent(any(), any(), any()) }
        }

        beforeTest {
            db.dsl.deleteFrom(AUTH_CODE).execute()
            db.dsl.deleteFrom(CONSENTS).execute()
        }

        "address goes to the mailing group only after the confirmation" {
            val f = Fixture()

            f.service.request(product, " Ctenar@Example.com ", "ip") shouldBe true
            f.verifyMailed(1)
            f.service.isValid(product, f.tokens.single()) shouldBe true
            f.verifySubscribed(0)
            f.consents().size shouldBe 0

            f.service.confirm(product, f.tokens.single(), "123", "ip") shouldBe ReleaseNotificationResult.DONE
            val consent = f.consents().single()
            consent.originProductId shouldBe product.id
            verify(exactly = 1) { f.mailingApi.subscribeWithConfirmedConsent(email, "123", "ip") }
            f.service.confirm(product, f.tokens.single(), "123", "ip") shouldBe ReleaseNotificationResult.DONE
            f.consents().single().id shouldBe consent.id
        }

        "consents from more pages stay valid, a repeated click changes none of them" {
            val f = Fixture()
            val second = product.copy(common = product.common.copy(id = "second"))
            f.consentService.giveConsent(email, ConsentType.NEWS)
            f.service.request(product, email, "ip")
            f.service.request(second, email, "ip")

            f.service.confirm(product, f.tokens[0], "123", "ip") shouldBe ReleaseNotificationResult.DONE
            f.service.confirm(second, f.tokens[1], "123", "ip") shouldBe ReleaseNotificationResult.DONE
            f.service.confirm(product, f.tokens[0], "123", "ip") shouldBe ReleaseNotificationResult.DONE
            f.consents().map { it.originProductId } shouldContainExactlyInAnyOrder listOf(null, product.id, "second")
        }

        "parallel clicks record one consent" {
            val f = Fixture()
            f.service.request(product, email, "ip")
            val start = CountDownLatch(1)
            val clicks = List(8) {
                CompletableFuture.supplyAsync({
                    start.await()
                    f.service.confirm(product, f.tokens.single(), "123", "ip")
                }, Executors.newVirtualThreadPerTaskExecutor())
            }
            start.countDown()
            clicks.map { it.join() }.toSet() shouldBe setOf(ReleaseNotificationResult.DONE)
            f.consents().size shouldBe 1
        }

        "new consent replaces the earlier ones when the person unsubscribed before" {
            val f = Fixture()
            f.consentService.giveConsent(email, ConsentType.NEWS)
            f.consentService.giveConsent(email, ConsentType.NEWS, product.id)
            val earlier = f.consents().map { it.id }
            every { f.mailingApi.subscribeWithConfirmedConsent(any(), any(), any()) } returns ConfirmedSubscriptionResult.RESUBSCRIBED
            f.service.request(product, email, "ip")

            f.service.confirm(product, f.tokens.single(), "123", "ip") shouldBe ReleaseNotificationResult.DONE
            f.consents().single().let {
                it.originProductId shouldBe product.id
                earlier shouldNotContain it.id
            }
        }

        "used link does not subscribe a person who unsubscribed after it, a new request does" {
            val f = Fixture()
            f.service.request(product, email, "ip")
            f.service.confirm(product, f.tokens[0], "123", "ip") shouldBe ReleaseNotificationResult.DONE
            f.consentService.revokeConsent(email, ConsentType.NEWS)

            f.service.confirm(product, f.tokens[0], "123", "ip") shouldBe ReleaseNotificationResult.INVALID
            f.verifySubscribed(1)
            f.consents().size shouldBe 0

            f.service.request(product, email, "ip")
            f.service.confirm(product, f.tokens[1], "123", "ip") shouldBe ReleaseNotificationResult.DONE
            f.consents().size shouldBe 1
        }

        "used link does not work after unsubscribing also when there was an earlier consent" {
            val f = Fixture()
            f.consentService.giveConsent(email, ConsentType.NEWS, product.id)
            f.service.request(product, email, "ip")
            f.service.confirm(product, f.tokens.single(), "123", "ip") shouldBe ReleaseNotificationResult.DONE
            f.consents().size shouldBe 2
            f.consentService.revokeConsent(email, ConsentType.NEWS)

            f.service.confirm(product, f.tokens.single(), "123", "ip") shouldBe ReleaseNotificationResult.INVALID
            f.verifySubscribed(1)
        }

        "address that cannot get e-mails gets no consent" {
            val f = Fixture()
            every { f.mailingApi.subscribeWithConfirmedConsent(any(), any(), any()) } returns ConfirmedSubscriptionResult.REFUSED
            f.service.request(product, email, "ip")

            f.service.confirm(product, f.tokens.single(), "123", "ip") shouldBe ReleaseNotificationResult.REFUSED
            f.consents().size shouldBe 0
        }

        "consent is not recorded when the mailing service refuses the address" {
            val f = Fixture()
            every { f.mailingApi.subscribeWithConfirmedConsent(any(), any(), any()) } throws IllegalStateException("refused")
            f.service.request(product, email, "ip")

            shouldThrow<IllegalStateException> { f.service.confirm(product, f.tokens.single(), "123", "ip") }
            f.consents().size shouldBe 0
        }

        "wrong, expired and foreign link confirms nothing" {
            val f = Fixture()
            f.service.request(product, email, "ip")
            val token = f.tokens.single()

            f.service.confirm(product, "", "123", "ip") shouldBe ReleaseNotificationResult.INVALID
            f.service.confirm(product, "nonsense", "123", "ip") shouldBe ReleaseNotificationResult.INVALID
            f.service.confirm(product.copy(common = product.common.copy(id = "other")), token, "123", "ip") shouldBe ReleaseNotificationResult.INVALID
            db.dsl
                .update(AUTH_CODE)
                .set(AUTH_CODE.VALID_TO, Instant.now().minusSeconds(5))
                .execute()
            f.service.isValid(product, token) shouldBe false
            f.service.confirm(product, token, "123", "ip") shouldBe ReleaseNotificationResult.INVALID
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

            every { f.mailingApi.subscribeWithConfirmedConsent(any(), any(), any()) } throws IllegalStateException("down")
            shouldThrow<IllegalStateException> { f.service.confirm(product, f.tokens.last(), "123", "ip") }
        }

        "delivered e-mail template gets all its variables, texts are the same in a new installation" {
            val f = Fixture()
            val variables = slot<Map<String, String>>()
            every { f.mailer.send(any<String>(), any<String>(), capture(variables)) } returns Unit
            val longEmail = "a".repeat(242) + "@example.com"
            f.service.request(product.copy(title = "Kniha & text"), longEmail, "ip") shouldBe true
            f.service.confirm(product, f.tokens.single(), "123", "ip") shouldBe ReleaseNotificationResult.DONE
            f.consents(longEmail).size shouldBe 1

            val migration = File("src/main/resources/db/migration/V13__release_notification_confirmation.sql").readText()
            db.dsl.execute(migration)
            db.dsl.execute(File("src/main/resources/db/migration/V18__email_formatting.sql").readText())
            val repository = EmailTemplateRepository(db.dsl)

            fun render(name: String, address: String): String {
                val config = mapOf("mailer.sender.name" to name, "mailer.sender.address" to address, "web.baseUrl" to "https://web")
                val common = CommonEmailVariables(
                    mockk { every { findConfig(any()) } answers { config[firstArg()] } },
                    mockk { every { getEntries() } returns mapOf("personal-data.protection.url" to "/privacy") }
                )
                val mailer = EmailTemplateMailer(repository, mockk(), common)
                return mailer.render(mailer.requireTemplate("release-notification-confirmation"), variables.captured).bodyHtml
            }
            val html = render("Jan", "Street 1")
            html shouldContain "(Jan, Street 1) v souladu"
            html shouldContain "S pozdravem<br>Jan<br>Street 1</p>"
            html shouldContain "href=\"https://web/privacy\""
            render("Jan", "").let {
                it shouldContain "(Jan) v souladu"
                it shouldContain "S pozdravem<br>Jan</p>"
            }
            render("", "").let {
                it shouldNotContain "("
                it shouldContain "S pozdravem</p>"
                it shouldNotContain "{{"
            }
            html shouldContain "href=\"https://web/${f.tokens.single()}\""
            html shouldContain "Kniha &amp; text"
            html shouldNotContain "{{"

            val newInstallation = File("src/main/resources/sql/insert_config.sql").readText() +
                File("src/main/resources/sql/insert_localisation.sql").readText()
            val consent = File("src/main/resources/db/migration/V14__release_notification_consent.sql").readText()
            val refused = File("src/main/resources/db/migration/V15__release_notification_refused.sql").readText()
            // Texts of e-mails are compared in DefaultEmailTemplatesTest.
            (migration + consent + refused)
                .lines()
                .filter { it.startsWith("('") && !it.startsWith("('email-") }
                .also { it.size shouldBe 7 }
                .forEach { newInstallation shouldContain it.removeSuffix(",") }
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
