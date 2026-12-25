package org.xbery.artbeams.common.security

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class PersonalDataMaskerTest :
    StringSpec({
        "masks e-mail addresses, also in a URL" {
            PersonalDataMasker.mask("Refused jana@example.com") shouldBe "Refused j***@example.com"
            PersonalDataMasker.mask("GET /v1?to=jana%40example.com failed") shouldBe "GET /v1?to=*** failed"
        }

        "masks tokens" {
            val token = "0123456789abcdef".repeat(4)
            PersonalDataMasker.mask("https://example.com/unsubscribe?token=$token failed") shouldBe "https://example.com/unsubscribe?*** failed"
            PersonalDataMasker.mask("code aB3+xY/9aB3+xY/9aB3+xY/9== is not valid") shouldBe "code *** is not valid"
        }

        "keeps entity IDs, class names and common texts" {
            val text = "OrderItem 1b4e28ba-2fa1-11d2-883f-0016d3cca427: org.springframework.dao.EmptyResultDataAccessException at line 123"
            PersonalDataMasker.mask(text) shouldBe text
        }
    })
