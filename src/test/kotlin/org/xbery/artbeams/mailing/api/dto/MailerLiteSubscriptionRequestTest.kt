package org.xbery.artbeams.mailing.api.dto

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.xbery.artbeams.common.json.ObjectMappers

class MailerLiteSubscriptionRequestTest :
    StringSpec({
        fun fields(name: String?): Any? {
            val request = MailerLiteSubscriptionRequest("ctenar@example.com", MailerLiteSubscriberFields(name, null), listOf("123"), null)
            return ObjectMappers.DEFAULT_MAPPER.readValue(ObjectMappers.DEFAULT_MAPPER.writeValueAsString(request), Map::class.java)["fields"]
        }

        "unknown name is not sent, so the stored one stays" {
            fields(null) shouldBe emptyMap<String, Any>()
            fields("Jana") shouldBe mapOf("name" to "Jana")
            fields("") shouldBe mapOf("name" to "")
        }
    })
