package org.xbery.artbeams.simpleshop.service

import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.xbery.artbeams.common.error.ForbiddenException
import org.xbery.artbeams.common.error.StatusCode
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.error.OperationException
import org.xbery.artbeams.simpleshop.config.SimpleShopConfig
import org.xbery.artbeams.simpleshop.domain.SimpleShopInvoice

class SimpleShopCallbackVerifierTest :
    StringSpec({
        val webhookSecret = "webhook-secret-0123456789abcdef0123456789"
        val deliverySecret = "delivery-secret-0123456789abcdef012345678"

        fun verifier(
            config: Map<String, String?>,
            verifyViaApi: Boolean = false,
            apiClient: SimpleShopApiClient = mockk()
        ): SimpleShopCallbackVerifier {
            val appConfig = mockk<AppConfig>()
            every { appConfig.findConfig(any()) } answers { config[firstArg()] }
            every {
                appConfig.findConfigOrDefault(Boolean::class, SimpleShopConfig.VERIFY_PAYMENT_VIA_API_KEY, false)
            } returns verifyViaApi
            return SimpleShopCallbackVerifier(SimpleShopConfig(appConfig), apiClient)
        }

        val bothSecrets = mapOf(
            SimpleShopConfig.WEBHOOK_SECRET_KEY to webhookSecret,
            SimpleShopConfig.DELIVERY_PAGE_SECRET_KEY to deliverySecret
        )

        "accepts correct webhook secret" {
            shouldNotThrowAny { verifier(bothSecrets).verifyWebhookSecret(webhookSecret) }
        }

        "rejects wrong, missing and delivery page secret for webhook when webhook secret is configured" {
            val v = verifier(bothSecrets)
            shouldThrow<ForbiddenException> { v.verifyWebhookSecret("x$webhookSecret") }
            shouldThrow<ForbiddenException> { v.verifyWebhookSecret(webhookSecret.dropLast(1)) }
            shouldThrow<ForbiddenException> { v.verifyWebhookSecret(null) }
            shouldThrow<ForbiddenException> { v.verifyWebhookSecret(deliverySecret) }
        }

        "falls back to delivery page secret for webhooks when webhook secret is not configured" {
            val v = verifier(mapOf(SimpleShopConfig.DELIVERY_PAGE_SECRET_KEY to deliverySecret))
            shouldNotThrowAny { v.verifyWebhookSecret(deliverySecret) }
        }

        "rejects all callbacks when secrets are not configured or are placeholders" {
            val v = verifier(mapOf(SimpleShopConfig.DELIVERY_PAGE_SECRET_KEY to "???"))
            shouldThrow<ForbiddenException> { v.verifyWebhookSecret("???") }
            shouldThrow<ForbiddenException> { v.verifyDeliveryPageSecret("???") }
            shouldThrow<ForbiddenException> { verifier(emptyMap()).verifyDeliveryPageSecret("") }
        }

        "verifies delivery page secret" {
            val v = verifier(bothSecrets)
            shouldNotThrowAny { v.verifyDeliveryPageSecret(deliverySecret) }
            shouldThrow<ForbiddenException> { v.verifyDeliveryPageSecret(webhookSecret) }
        }

        "constant time comparison compares whole values" {
            SimpleShopCallbackVerifier.constantTimeEquals("abc", "abc") shouldBe true
            SimpleShopCallbackVerifier.constantTimeEquals("abc", "abd") shouldBe false
            SimpleShopCallbackVerifier.constantTimeEquals("abc", "abcd") shouldBe false
            SimpleShopCallbackVerifier.constantTimeEquals("", "abc") shouldBe false
        }

        "skips API verification when disabled" {
            val apiClient = mockk<SimpleShopApiClient>()
            shouldNotThrowAny { verifier(bothSecrets, false, apiClient).verifyPaymentViaApiIfEnabled(null, "2512010001") }
            verify(exactly = 0) { apiClient.getInvoice(any()) }
        }

        "API verification accepts paid document of the order" {
            val apiClient = mockk<SimpleShopApiClient>()
            every { apiClient.getInvoice("123") } returns SimpleShopInvoice("123", "2025001", "2512010001", null, 2 or 4)
            shouldNotThrowAny { verifier(bothSecrets, true, apiClient).verifyPaymentViaApiIfEnabled("123", "2512010001") }
        }

        "API verification rejects missing, unpaid, cancelled or foreign document" {
            val apiClient = mockk<SimpleShopApiClient>()
            every { apiClient.getInvoice("1") } returns SimpleShopInvoice("1", null, "2512010001", null, 4)
            every { apiClient.getInvoice("2") } returns SimpleShopInvoice("2", null, "2512010001", null, 2 or 8)
            every { apiClient.getInvoice("3") } returns SimpleShopInvoice("3", null, "2512019999", null, 2)
            val v = verifier(bothSecrets, true, apiClient)
            shouldThrow<ForbiddenException> { v.verifyPaymentViaApiIfEnabled(null, "2512010001") }
            shouldThrow<ForbiddenException> { v.verifyPaymentViaApiIfEnabled("1", "2512010001") }
            shouldThrow<ForbiddenException> { v.verifyPaymentViaApiIfEnabled("2", "2512010001") }
            shouldThrow<ForbiddenException> { v.verifyPaymentViaApiIfEnabled("3", "2512010001") }
        }

        "API verification reports unavailable SimpleShop API as temporary failure" {
            val apiClient = mockk<SimpleShopApiClient>()
            every { apiClient.getInvoice("5") } returns null
            val ex = shouldThrow<OperationException> {
                verifier(bothSecrets, true, apiClient).verifyPaymentViaApiIfEnabled("5", "2512010001")
            }
            ex.statusCode shouldBe StatusCode.SERVICE_UNAVAILABLE
        }
    })
