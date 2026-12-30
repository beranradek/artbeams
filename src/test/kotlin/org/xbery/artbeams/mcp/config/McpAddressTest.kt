package org.xbery.artbeams.mcp.config

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.xbery.artbeams.config.repository.AppConfig

class McpAddressTest :
    StringSpec({
        fun address(website: String?, setting: String = ""): String? {
            val appConfig = mockk<AppConfig> { every { findConfig("web.baseUrl") } returns website }
            return McpAddress(McpProperties(enabled = true, baseUrl = setting), appConfig).let { if (it.isAvailable) it.issuer else null }
        }

        "the address is taken from the configuration of the website in the form to which the application redirects" {
            listOf(
                "https://www.example.com",
                "https://www.example.com/",
                "http://www.example.com",
                "https://example.com",
                " http://example.com "
            ).forEach {
                withClue(it) { address(it) shouldBe "https://www.example.com" }
            }
            address("http://localhost:8080") shouldBe "http://localhost:8080"
        }

        "a wrong address of the website switches the server off" {
            listOf(
                null,
                "",
                "example.com",
                "https://www.example.com/blog",
                "https://www.example.com:8443",
                "ftp://example.com",
                "https://a@example.com",
                "https://x y"
            ).forEach { withClue(it) { address(it) shouldBe null } }
        }

        "the setting of the server goes first and must use https" {
            address("https://www.example.com", "https://cms.example.org/") shouldBe "https://cms.example.org"
            address(null, "http://localhost:8080") shouldBe "http://localhost:8080"
            listOf("http://cms.example.org", "https://cms.example.org/x", "cms").forEach {
                withClue(it) { address("https://www.example.com", it) shouldBe null }
            }
        }
    })
