package org.xbery.artbeams.emailtemplates.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.maps.shouldContainAll
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk

/**
 * @author Radek Beran
 */
class CommonEmailVariablesTest :
    StringSpec({
        fun values(config: Map<String, String>, privacyPage: String?) = CommonEmailVariables(
            mockk { every { findConfig(any()) } answers { config[firstArg()] } },
            mockk { every { getEntries() } returns listOfNotNull(privacyPage?.let { "personal-data.protection.url" to it }).toMap() }
        ).values()

        "takes the sender and the website from the configuration" {
            val config = mapOf(
                "mailer.sender.name" to "Jan",
                "mailer.sender.address" to " Street 1 ",
                "web.name" to "Web",
                "web.baseUrl" to "https://web/"
            )
            values(config, "/privacy") shouldBe mapOf(
                "senderName" to "Jan",
                "senderAddress" to "Street 1",
                "webName" to "Web",
                "webUrl" to "https://web",
                "privacyUrl" to "https://web/privacy"
            )
        }

        "keeps a full address of the privacy page" {
            values(mapOf("web.baseUrl" to "https://web"), "https://other/privacy") shouldContainAll
                mapOf("privacyUrl" to "https://other/privacy")
        }

        "missing values are empty" {
            values(emptyMap(), null).values.toSet() shouldBe setOf("")
        }
    })
