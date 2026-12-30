package org.xbery.artbeams.mcp.oauth

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.xbery.artbeams.common.persistence.MutableClock
import org.xbery.artbeams.mcp.config.McpProperties
import tools.jackson.databind.json.JsonMapper
import java.time.Instant

class RedirectUriPolicyTest :
    StringSpec({
        val policy = RedirectUriPolicy(McpProperties(redirectHosts = setOf("claude.ai")))

        "only an application on the computer and hosts from the settings are allowed" {
            listOf("http://localhost:1/cb", "http://127.0.0.1/cb", "http://[::1]:5/cb", "https://claude.ai/api/mcp/auth_callback").forEach {
                withClue(it) { policy.isAllowed(it) shouldBe true }
            }
            listOf(
                "http://claude.ai/cb",
                "https://claude.ai:444/cb",
                "https://sub.claude.ai/cb",
                "https://claude.ai.evil.com/cb",
                "https://localhost/cb",
                "http://user@localhost/cb",
                "http://localhost/cb#x",
                "http://localhost@evil.com/",
                "custom://cb",
                "javascript:alert(1)",
                "/cb",
                "",
                "http://localhost/" + "a".repeat(500)
            ).forEach { withClue(it) { policy.isAllowed(it) shouldBe false } }
        }

        "only the port can differ, and only on the computer of the user" {
            val registered = setOf("http://localhost:1/cb", "https://claude.ai/cb")
            policy.matches("http://localhost:2222/cb", registered) shouldBe true
            policy.matches("http://localhost/cb", registered) shouldBe true
            policy.matches("https://claude.ai/cb", registered) shouldBe true
            listOf(
                "http://localhost:2222/other",
                "http://127.0.0.1:1/cb",
                "http://localhost:1/cb?x=1",
                "https://claude.ai/other",
                "https://evil.com/cb"
            ).forEach {
                withClue(it) { policy.matches(it, registered) shouldBe false }
            }
        }

        "a description of a client is loaded only from allowed hosts and must describe its own address" {
            val properties = McpProperties(clientMetadataHosts = setOf("claude.ai"), redirectHosts = setOf("claude.ai"))
            val loader = ClientMetadataLoader(properties, policy, MutableClock(Instant.EPOCH))
            loader.isMetadataUrl("https://claude.ai/oauth/client") shouldBe true
            listOf(
                "http://claude.ai/x",
                "https://claude.ai",
                "https://claude.ai:8443/x",
                "https://169.254.169.254/x",
                "https://claude.ai@evil.com/x",
                "https://evil.com/claude.ai"
            ).forEach { withClue(it) { loader.isMetadataUrl(it) shouldBe false } }

            fun parse(json: String) = loader.parse("https://claude.ai/c", JsonMapper.shared().readTree(json), Instant.EPOCH)
            val client = parse(
                """{"client_id":"https://claude.ai/c","client_name":"Claude\u202e  Code","redirect_uris":["http://localhost/cb","https://evil.com/cb"]}"""
            )
            client.name shouldBe "Claude Code"
            client.redirectUris shouldBe setOf("http://localhost/cb")
            shouldThrow<IllegalArgumentException> { parse("""{"client_id":"https://claude.ai/other","redirect_uris":["http://localhost/cb"]}""") }
            shouldThrow<IllegalArgumentException> { parse("""{"client_id":"https://claude.ai/c","redirect_uris":["https://evil.com/cb"]}""") }
        }
    })
