package org.xbery.artbeams.common.security

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.concurrent.shouldCompleteWithin
import io.kotest.matchers.shouldBe
import java.util.concurrent.TimeUnit

class PersonalDataMaskerTest :
    StringSpec({
        "masks e-mail addresses, also in a URL" {
            PersonalDataMasker.mask("Refused jana@example.com") shouldBe "Refused j***@example.com"
            PersonalDataMasker.mask("GET /v1?to=jana%40example.com failed") shouldBe "GET /v1?to=*** failed"
        }

        "masks tokens" {
            val token = "0123456789abcdef".repeat(4)
            PersonalDataMasker.mask("https://example.com/unsubscribe?token=$token failed") shouldBe "https://example.com/unsubscribe?token=*** failed"
            PersonalDataMasker.mask("code aB3+xY9aB3+xY9aB3+xY9aB3== is not valid") shouldBe "code ***== is not valid"
        }

        "masks values of a row in database errors, also with more lines" {
            PersonalDataMasker.mask("null value\n  Detail: Failing row contains (1, Jana Nova, text\n  atentni\nof comment).\n  Where: here") shouldBe
                "null value\n  Detail: Failing row contains (***\n  Where: here"
            PersonalDataMasker.mask("duplicate key \"users_login\"\n  Detail: Key (login)=(jana) already exists.") shouldBe
                "duplicate key \"users_login\"\n  Detail: Key (login)=***"
        }

        "keeps entity IDs, class names and common texts" {
            val id = "1b4e28ba-2fa1-11d2-883f-0016d3cca427"
            listOf(
                "OrderItem $id: org.springframework.dao.EmptyResultDataAccessException at line 123",
                "Authentication failed for userId=$id (orderId=$id, refundRequestId=$id)",
                "Download of product $id/kurz-malovani-pro-zacatecniky-2026 failed, GET /admin/orders/$id"
            ).forEach { PersonalDataMasker.mask(it) shouldBe it }
        }

        "long text without spaces does not block the application" {
            shouldCompleteWithin(5, TimeUnit.SECONDS) { PersonalDataMasker.mask("aB3".repeat(100_000)) shouldBe "***" }
        }
    })
