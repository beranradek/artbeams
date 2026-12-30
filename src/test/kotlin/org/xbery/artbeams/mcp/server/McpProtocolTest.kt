package org.xbery.artbeams.mcp.server

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.xbery.artbeams.articles.ArticleTestServices
import org.xbery.artbeams.mcp.access.domain.McpScope
import org.xbery.artbeams.mcp.oauth.AgentPrincipal
import tools.jackson.databind.JsonNode

class McpProtocolTest :
    StringSpec({
        val list = ReadTool("article_list", "List", "Lists", McpScope.ARTICLES_READ, AdminRequests.ARTICLES, ToolInput { page() }) { "x" }
        val hidden = ReadTool("media_list", "List", "Lists", McpScope.MEDIA_READ, AdminRequests.MEDIA, ToolInput {}) { "x" }
        val executor = mockk<McpToolExecutor> {
            every { isAllowed(any(), any()) } answers { firstArg<McpTool>() == list }
            every { execute(any(), any(), any()) } answers { ToolResult(mapOf("arguments" to thirdArg<Map<String, Any?>>())) }
        }
        val protocol = McpProtocol(mockk { every { tools } returns listOf(list, hidden) }, executor)
        val agent = AgentPrincipal(ArticleTestServices.user("u1"), emptySet(), "Test", emptyMap())

        fun send(body: String, headers: McpHeaders = McpHeaders("2025-11-25", null, null)): Pair<Int, JsonNode?> {
            val response = protocol.handle(body.toByteArray(), headers, agent)
            return response.status to response.body?.let { McpJson.read(McpJson.write(it)) }
        }

        fun request(method: String, params: String = "{}") = """{"jsonrpc":"2.0","id":7,"method":"$method","params":$params}"""

        fun stateless(method: String, params: String = "", version: String = "2026-07-28") = request(
            method,
            """{$params"_meta":{"io.modelcontextprotocol/protocolVersion":"$version","io.modelcontextprotocol/clientCapabilities":{}}}"""
        )

        fun code(response: Pair<Int, JsonNode?>) = response.second
            ?.path("error")
            ?.path("code")
            ?.intValue(0)

        "versions with a handshake" {
            val (status, body) = send(request("initialize", """{"protocolVersion":"2025-06-18"}"""), McpHeaders(null, null, null))
            status shouldBe 200
            body?.path("id")?.intValue() shouldBe 7
            body?.path("result")?.path("protocolVersion")?.stringValue() shouldBe "2025-06-18"
            send(
                request("initialize", """{"protocolVersion":"1999-01-01"}""")
            ).second?.path("result")?.path("protocolVersion")?.stringValue() shouldBe
                "2025-11-25"
            send("""{"jsonrpc":"2.0","method":"notifications/initialized"}""") shouldBe (202 to null)
            send(request("ping")).first shouldBe 200
        }

        "only allowed tools are listed, with schemas and marks" {
            val tools = send(request("tools/list")).second?.path("result")?.path("tools")
            tools?.size() shouldBe 1
            tools?.path(0)?.path("name")?.stringValue() shouldBe "article_list"
            tools
                ?.path(0)
                ?.path("annotations")
                ?.path("readOnlyHint")
                ?.booleanValue() shouldBe true
            tools
                ?.path(0)
                ?.path("inputSchema")
                ?.path("additionalProperties")
                ?.booleanValue() shouldBe false
        }

        "the version without a handshake" {
            val listed = send(stateless("tools/list"), McpHeaders("2026-07-28", "tools/list", null))
            listed.first shouldBe 200
            listed.second
                ?.path("result")
                ?.path("resultType")
                ?.stringValue() shouldBe "complete"
            listed.second
                ?.path("result")
                ?.path("cacheScope")
                ?.stringValue() shouldBe "private"

            val versions = send(
                stateless("server/discover"),
                McpHeaders("2026-07-28", "server/discover", null)
            ).second?.path("result")?.path("supportedVersions")
            versions?.values()?.map { it.stringValue() }.orEmpty() shouldContain "2026-07-28"

            val call = stateless("tools/call", """"name":"article_list","arguments":{"limit":5},""")
            send(call, McpHeaders("2026-07-28", "tools/call", "article_list")).first shouldBe 200
            send(call, McpHeaders("2026-07-28", "tools/call", "=?base64?YXJ0aWNsZV9saXN0?=")).first shouldBe 200
            listOf(
                McpHeaders("2026-07-28", "tools/call", "media_list"),
                McpHeaders("2026-07-28", "tools/list", "article_list"),
                McpHeaders("2026-07-28", "tools/call", null),
                McpHeaders("2025-11-25", "tools/call", "article_list")
            ).forEach { code(send(call, it)) shouldBe -32020 }

            val unknown = send(stateless("tools/list", version = "2030-01-01"), McpHeaders("2030-01-01", "tools/list", null))
            unknown.first shouldBe 400
            code(unknown) shouldBe -32022
            send(stateless("initialize"), McpHeaders("2026-07-28", "initialize", null)).first shouldBe 404
        }

        "wrong messages are refused" {
            code(send("{")) shouldBe -32700
            code(send("[]")) shouldBe -32600
            code(send("null")) shouldBe -32600
            code(send("")) shouldBe -32600
            code(send("""{"id":1,"method":"ping"}""")) shouldBe -32600
            code(send("""{"jsonrpc":"2.0","id":{},"method":"ping"}""")) shouldBe -32600
            code(send(request("resources/list"))) shouldBe -32601
            code(send(request("tools/call", """{"name":"unknown"}"""))) shouldBe -32602
            code(send(request("tools/call", """{"name":"article_list","arguments":[1]}"""))) shouldBe -32602
            code(send(request("ping"), McpHeaders("1.0", null, null))) shouldBe -32022
        }
    })
