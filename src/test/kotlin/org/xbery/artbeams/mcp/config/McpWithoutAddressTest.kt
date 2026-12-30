package org.xbery.artbeams.mcp.config

import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldEndWith
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.mcp.McpTestServer

@EnabledIf(DockerCondition::class)
class McpWithoutAddressTest :
    StringSpec({
        "without an address the application starts and nothing of the server answers" {
            McpTestServer("mcp.base-url" to "").use { server ->
                listOf(
                    get("/.well-known/oauth-protected-resource/mcp"),
                    get("/.well-known/oauth-authorization-server"),
                    get("/oauth2/authorize?client_id=x").session(server.session("admin")),
                    post("/oauth2/register").contentType("application/json").content("{}"),
                    post("/oauth2/token"),
                    post("/mcp").contentType("application/json").content("{}")
                ).forEach { server.call(it).status shouldBe 404 }
                val page = server.call(get("/admin/agents").session(server.session("admin")))
                page.status shouldBe 200
                page.contentAsString.contains("Agents cannot connect") shouldBe true
                server.call(get("/admin/agents")).getHeader("Location").orEmpty() shouldEndWith "/login"
            }
        }
    })
