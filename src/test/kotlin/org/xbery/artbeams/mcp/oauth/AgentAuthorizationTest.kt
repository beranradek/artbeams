package org.xbery.artbeams.mcp.oauth

import io.kotest.assertions.withClue
import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.jooq.schema.tables.references.AGENT_AUTHORIZATIONS
import org.xbery.artbeams.jooq.schema.tables.references.USER_ACTIVITY_LOG
import org.xbery.artbeams.jooq.schema.tables.references.USER_ROLE
import org.xbery.artbeams.mcp.McpTestServer
import org.xbery.artbeams.mcp.McpTestServer.Companion.REDIRECT_URI
import org.xbery.artbeams.mcp.McpTestServer.Companion.RESOURCE
import org.xbery.artbeams.mcp.access.service.AgentAccessService
import org.xbery.artbeams.mcp.server.McpToolRegistry
import java.time.Duration

/** Login of agents with real Spring Security, templates and database. */
@EnabledIf(DockerCondition::class)
class AgentAuthorizationTest :
    StringSpec({
        lateinit var server: McpTestServer
        beforeSpec { server = McpTestServer() }
        afterSpec { server.close() }
        beforeTest { server.reset() }

        fun pass(duration: Duration) {
            server.articles.clock.now = server.articles.clock.now
                .plus(duration)
        }

        fun isAccepted(accessToken: String) = server.rpc(accessToken, "ping").status == 200

        "a client finds the login by standard metadata" {
            val refused = server.rpc(null, "tools/list")
            refused.status shouldBe 401
            val metadataUrl = "https://www.example.com/.well-known/oauth-protected-resource/mcp"
            refused.getHeader("WWW-Authenticate").orEmpty() shouldContain "resource_metadata=\"$metadataUrl\""

            val resource = server.json(server.call(get("/.well-known/oauth-protected-resource/mcp")))
            resource.path("resource").stringValue() shouldBe RESOURCE
            resource.path("authorization_servers").values().map { it.stringValue() } shouldContainExactly listOf("https://www.example.com")

            val metadata = server.json(server.call(get("/.well-known/oauth-authorization-server")))
            metadata.path("issuer").stringValue() shouldBe "https://www.example.com"
            metadata.path("code_challenge_methods_supported").values().map { it.stringValue() } shouldContainExactly listOf("S256")
            metadata.path("token_endpoint_auth_methods_supported").values().map { it.stringValue() } shouldContainExactly listOf("none")
            metadata.has("introspection_endpoint") shouldBe false
        }

        "the user logs in on the page of the application, allows a part of the scopes and the agent gets tokens" {
            val clientId = server.registeredClient()
            server.authorize(clientId, server.session(null)).redirectedUrl.orEmpty() shouldContain "/login"

            val session = server.session("admin")
            val consentUrl = requireNotNull(server.authorize(clientId, session).redirectedUrl)
            val page = server.call(get("/oauth2/consent").session(session).queryParam("state", server.parameter(consentUrl, "state")))
            page.status shouldBe 200
            page.contentAsString shouldContain "Test agent"
            page.contentAsString shouldContain "localhost (this computer)"
            page.getHeader("Content-Security-Policy").orEmpty() shouldContain "frame-ancestors 'none'"

            val callback = server.allow(clientId, session, consentUrl, "articles:read")
            callback shouldStartWith "$REDIRECT_URI?code="
            server.parameter(callback, "state") shouldBe "client-state"
            server.parameter(callback, "iss") shouldBe "https://www.example.com"

            val tokens = server.tokens(clientId, server.redeem(clientId, server.parameter(callback, "code")))
            server.toolNames(tokens.access).shouldContainExactlyInAnyOrder(
                "article_list",
                "article_get",
                "article_history_list",
                "article_history_get"
            )
            val record = server.database.dsl
                .selectFrom(USER_ACTIVITY_LOG)
                .fetchOne()
            record?.actionType shouldBe "AGENT_ACCESS_GRANTED"
            record?.details shouldBe "client=Test agent scopes=articles:read"
        }

        "tokens are only hashes in the database" {
            val tokens = server.connect("admin")
            val row = server.database.dsl
                .selectFrom(AGENT_AUTHORIZATIONS)
                .fetchOne()
                .toString()
            row shouldNotContain tokens.access
            row shouldNotContain tokens.refresh
        }

        "a user without a role for editing gets no access" {
            val clientId = server.registeredClient()
            server.authorize(clientId, server.session("member")).status shouldBe 403
            server.database.dsl.fetchCount(AGENT_AUTHORIZATIONS) shouldBe 0
        }

        "another user cannot use the consent of the first one" {
            val clientId = server.registeredClient()
            val consentUrl = requireNotNull(server.authorize(clientId, server.session("admin")).redirectedUrl)
            val other = server.session("redactor")
            server.call(get("/oauth2/consent").session(other).queryParam("state", server.parameter(consentUrl, "state"))).status shouldBe 404
            server.allow(clientId, other, consentUrl, "articles:read") shouldNotContain "code="
        }

        "wrong requests for access are refused" {
            val clientId = server.registeredClient()
            val admin = server.session("admin")
            listOf(
                "redirect_uri" to "https://evil.example.com/callback",
                "redirect_uri" to "http://localhost:5555/other",
                "redirect_uri" to null,
                "client_id" to "unknown"
            ).forEach { change ->
                withClue(change) { server.authorize(clientId, admin, change).status shouldBe 400 }
            }
            listOf(
                "code_challenge" to null,
                "code_challenge_method" to "plain",
                "resource" to "https://other.example.com/mcp",
                "scope" to "users:read"
            ).forEach { change ->
                withClue(change) {
                    val url = server.authorize(clientId, admin, change).redirectedUrl.orEmpty()
                    url shouldStartWith REDIRECT_URI
                    url shouldContain "error="
                }
            }
            // An application on the computer of the user can use any free port
            server.authorize(clientId, admin, "redirect_uri" to "http://localhost:6001/callback").redirectedUrl.orEmpty() shouldContain
                "/oauth2/consent"
        }

        "a refused consent gives no code" {
            val clientId = server.registeredClient()
            val session = server.session("admin")
            val consentUrl = requireNotNull(server.authorize(clientId, session).redirectedUrl)
            server.allow(clientId, session, consentUrl) shouldContain "error=access_denied"
        }

        "a code needs the verifier and can be used only once" {
            val clientId = server.registeredClient()
            server.redeem(clientId, server.code(clientId, "admin", "articles:read"), verifier = "x".repeat(50)).status shouldBe 400
            server.redeem(clientId, server.code(clientId, "admin", "articles:read"), redirectUri = "http://localhost:1/callback").status shouldBe 400

            val other = server.registeredClient()
            server.redeem(other, server.code(clientId, "admin", "articles:read")).status shouldNotBe 200

            val code = server.code(clientId, "admin", "articles:read")
            val tokens = server.tokens(clientId, server.redeem(clientId, code))
            isAccepted(tokens.access) shouldBe true
            server.redeem(clientId, code).status shouldBe 400
            // Reason: a second use means that the code was copied, so also tokens issued for it end.
            isAccepted(tokens.access) shouldBe false
        }

        "a code expires" {
            val clientId = server.registeredClient()
            val code = server.code(clientId, "admin", "articles:read")
            pass(Duration.ofMinutes(11))
            server.redeem(clientId, code).status shouldBe 400
        }

        "an access token expires and is renewed, a replaced refresh token ends the access" {
            val first = server.connect("admin")
            pass(Duration.ofMinutes(16))
            isAccepted(first.access) shouldBe false

            val second = server.tokens(first.clientId, server.refresh(first.clientId, first.refresh))
            isAccepted(second.access) shouldBe true
            second.refresh shouldNotBe first.refresh

            pass(Duration.ofMinutes(1))
            server.refresh(first.clientId, first.refresh).status shouldBe 400
            isAccepted(second.access) shouldBe false
            server.refresh(first.clientId, second.refresh).status shouldBe 400
        }

        "a refresh token replaced long ago ends the access of the thief" {
            val stolen = server.connect("admin")
            var thief = stolen
            repeat(3) { thief = server.tokens(stolen.clientId, server.refresh(stolen.clientId, thief.refresh)) }
            isAccepted(thief.access) shouldBe true

            server.refresh(stolen.clientId, stolen.refresh).status shouldBe 400
            isAccepted(thief.access) shouldBe false
            server.refresh(stolen.clientId, thief.refresh).status shouldBe 400
        }

        "a made-up refresh token with the id of the access does not end the access" {
            val tokens = server.connect("admin")
            val (id, random, signature) = tokens.refresh.split('.')
            pass(Duration.ofMinutes(1))
            listOf("$id.x", "$id.", "$id.$random", "$id.x.$signature", "$id.$random.x", "$id..").forEach {
                withClue(it) { server.refresh(tokens.clientId, it).status shouldBe 400 }
            }
            isAccepted(tokens.access) shouldBe true
            server.refresh(tokens.clientId, tokens.refresh).status shouldBe 200
        }

        "a replaced refresh token from an older version of the application, without a signature, ends the access" {
            val tokens = server.connect("admin")
            val id = tokens.refresh.substringBefore('.')
            val old = "$id.old"
            server.database.dsl
                .update(AGENT_AUTHORIZATIONS)
                .set(AGENT_AUTHORIZATIONS.REFRESH_TOKEN_HASH, TokenHashes.hash(old))
                .execute()
            val renewed = server.tokens(tokens.clientId, server.refresh(tokens.clientId, old))
            pass(Duration.ofMinutes(1))
            isAccepted(renewed.access) shouldBe true
            server.refresh(tokens.clientId, old).status shouldBe 400
            isAccepted(renewed.access) shouldBe false
        }

        "a repeated request does not end the access" {
            val first = server.connect("admin")
            val second = server.tokens(first.clientId, server.refresh(first.clientId, first.refresh))
            server.refresh(first.clientId, first.refresh).status shouldBe 400
            isAccepted(second.access) shouldBe true
        }

        "an access that is renewed all the time ends after the longest allowed time" {
            var tokens = server.connect("admin")
            repeat(6) {
                pass(Duration.ofDays(13))
                tokens = server.tokens(tokens.clientId, server.refresh(tokens.clientId, tokens.refresh))
            }
            pass(Duration.ofDays(13))
            server.refresh(tokens.clientId, tokens.refresh).status shouldBe 400
        }

        "a refresh token expires and is valid only for its client" {
            val tokens = server.connect("admin")
            server.refresh(server.registeredClient(), tokens.refresh).status shouldBe 400
            pass(Duration.ofDays(15))
            server.refresh(tokens.clientId, tokens.refresh).status shouldBe 400
        }

        "tokens for another server are refused" {
            val tokens = server.connect("admin")
            server
                .token(
                    "grant_type" to "refresh_token",
                    "client_id" to tokens.clientId,
                    "refresh_token" to tokens.refresh,
                    "resource" to "https://other.example.com/mcp"
                ).status shouldBe 400
            server.database.dsl
                .update(AGENT_AUTHORIZATIONS)
                .set(AGENT_AUTHORIZATIONS.RESOURCE, "https://other.example.com/mcp")
                .execute()
            isAccepted(tokens.access) shouldBe false
        }

        "access ends by revocation, by the administration, and with the role of the user" {
            val revoked = server.connect("admin")
            server.call(post("/oauth2/revoke").param("client_id", revoked.clientId).param("token", revoked.refresh)).status shouldBe 200
            isAccepted(revoked.access) shouldBe false

            val ended = server.connect("admin")
            server.context.getBean(AgentAccessService::class.java).revokeAll("admin")
            isAccepted(ended.access) shouldBe false

            val withoutRole = server.connect("redactor")
            server.database.dsl
                .deleteFrom(USER_ROLE)
                .where(USER_ROLE.USER_ID.eq("redactor"))
                .execute()
            isAccepted(withoutRole.access) shouldBe false
        }

        "a token does not open the administration and a session does not open the server" {
            val tokens = server.connect("admin")
            listOf("/admin/articles", "/admin/users", "/admin/agents").forEach { path ->
                withClue(path) {
                    server.call(get(path).header("Authorization", "Bearer ${tokens.access}")).redirectedUrl.orEmpty() shouldContain
                        "/login"
                }
            }
            val ping = """{"jsonrpc":"2.0","id":1,"method":"ping"}"""
            server.call(post("/mcp").session(server.session("admin")).contentType("application/json").content(ping)).status shouldBe 401
            server.call(post("/mcp").queryParam("access_token", tokens.access).contentType("application/json").content(ping)).status shouldBe 401
        }

        "other addresses of the authorization server are closed" {
            val admin = server.session("admin")
            listOf("/oauth2/introspect", "/oauth2/jwks", "/oauth2/par", "/oauth2/anything").forEach { path ->
                withClue(path) { server.call(get(path).session(admin)).status shouldBe 403 }
            }
        }

        "a client can register only allowed return addresses" {
            server.register("https://claude.ai/api/mcp/auth_callback").status shouldBe 201
            listOf(
                "https://evil.example.com/cb",
                "http://claude.ai/cb",
                "javascript:alert(1)",
                "http://localhost.evil.com/cb",
                "https://a@claude.ai/"
            ).forEach {
                withClue(it) { server.register(it).status shouldBe 400 }
            }
        }

        "the overview shows own agents and only an administrator ends access of others" {
            val admin = server.connect("admin")
            val access = server.context.getBean(AgentAccessService::class.java)
            val redactor = server.session("redactor")
            server.call(get("/admin/agents").session(redactor)).contentAsString shouldNotContain "Test agent"
            val page = server.call(get("/admin/agents").session(server.session("admin")))
            page.contentAsString shouldContain "Test agent"
            page.contentAsString shouldContain RESOURCE

            val id = server.database.dsl
                .selectFrom(AGENT_AUTHORIZATIONS)
                .fetchOne()
                ?.id
            val csrf = Regex("name=\"_csrf\" value=\"([^\"]+)\"")
            val redactorPage = server.call(get("/admin/agents").session(redactor)).contentAsString
            csrf.find(redactorPage)?.let { token ->
                server.call(post("/admin/agents/$id/revoke").session(redactor).param("_csrf", token.groupValues[1])).status shouldBe 404
            }
            server.call(post("/admin/agents/$id/revoke").session(server.session("admin"))).status shouldBe 403
            isAccepted(admin.access) shouldBe true
            server.context
                .getBean(McpToolRegistry::class.java)
                .tools.size shouldBe 29
            access.revokeAll("admin")
            server.database.dsl
                .selectFrom(AGENT_AUTHORIZATIONS)
                .fetch()
                .shouldBeEmpty()
        }
    })
