package org.xbery.artbeams.mcp.server

import io.kotest.assertions.withClue
import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.web.access.WebInvocationPrivilegeEvaluator
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.jooq.schema.tables.references.USER_ACTIVITY_LOG
import org.xbery.artbeams.jooq.schema.tables.references.USER_ROLE
import org.xbery.artbeams.mcp.McpTestServer
import org.xbery.artbeams.mcp.access.domain.McpScope
import java.io.File

/** The allow-list of tools and the permission of each of them by the real security rules of the administration. */
@EnabledIf(DockerCondition::class)
class McpToolPermissionsTest :
    StringSpec({
        lateinit var server: McpTestServer
        lateinit var tools: List<McpTool>
        beforeSpec {
            // Reason: a test calls all tools more times in a minute than one user can.
            server = McpTestServer("mcp.limits.calls-per-minute" to "1000")
            tools = server.context.getBean(McpToolRegistry::class.java).tools
        }
        afterSpec { server.close() }
        beforeTest { server.reset() }

        "the server has exactly the allowed tools" {
            tools.map { it.name }.shouldContainExactlyInAnyOrder(ALLOWED_TOOLS)
            val tokens = server.connect("admin")
            server.toolNames(tokens.access).shouldContainExactlyInAnyOrder(ALLOWED_TOOLS)
        }

        "tools that change something are marked, need a scope for changes and are only create, update and upload" {
            tools.forEach { tool ->
                withClue(tool.name) {
                    val isChange = tool.name.substringAfterLast("_") in setOf("create", "update", "upload")
                    (tool is ChangeTool) shouldBe isChange
                    tool.scope.value.endsWith(":write") shouldBe isChange
                    tool.adminRequest.method.name() shouldBe if (isChange) "POST" else "GET"
                }
            }
        }

        "each tool has the permission of the administration" {
            val evaluator = server.context.getBean(WebInvocationPrivilegeEvaluator::class.java)
            tools.forEach { tool ->
                fun isAllowed(role: String) = evaluator.isAllowed(
                    "",
                    tool.adminRequest.path,
                    tool.adminRequest.method.name(),
                    UsernamePasswordAuthenticationToken.authenticated(role, null, listOf(SimpleGrantedAuthority(role)))
                )
                withClue(tool.name) {
                    isAllowed("admin") shouldBe true
                    isAllowed("redactor") shouldBe (tool.name in REDACTOR_TOOLS)
                    isAllowed("member") shouldBe false
                    val anonymous = AnonymousAuthenticationToken("key", "anonymous", listOf(SimpleGrantedAuthority("ROLE_ANONYMOUS")))
                    evaluator.isAllowed("", tool.adminRequest.path, tool.adminRequest.method.name(), anonymous) shouldBe false
                }
            }
        }

        "a redactor sees and can call only tools for drafts of articles" {
            val tokens = server.connect("redactor")
            server.toolNames(tokens.access).shouldContainExactlyInAnyOrder(REDACTOR_TOOLS)
            (ALLOWED_TOOLS - REDACTOR_TOOLS.toSet()).forEach { name ->
                withClue(name) {
                    val answer = server.callTool(tokens.access, name)
                    answer.isError shouldBe true
                    answer.data.path("error").stringValue() shouldContain Regex("scope|no permission")
                }
            }
        }

        "a role that was changed after the login of the agent is valid at once" {
            val tokens = server.connect("admin")
            server.database.dsl
                .update(USER_ROLE)
                .set(USER_ROLE.ROLE_ID, "redactor")
                .where(USER_ROLE.USER_ID.eq("admin"))
                .execute()
            server.toolNames(tokens.access).shouldContainExactlyInAnyOrder(REDACTOR_TOOLS)
            (ALLOWED_TOOLS - REDACTOR_TOOLS.toSet()).forEach { name ->
                withClue(name) {
                    server
                        .callTool(tokens.access, name)
                        .data
                        .path("error")
                        .stringValue() shouldContain "no permission"
                }
            }
            server.database.dsl.fetchCount(USER_ACTIVITY_LOG, USER_ACTIVITY_LOG.IMPERSONATOR.isNotNull) shouldBe 0
        }

        "an agent uses only allowed scopes" {
            val tokens = server.connect("admin", "articles:read media:read")
            server.toolNames(tokens.access).shouldContainExactlyInAnyOrder(
                tools.filter { it.scope in setOf(McpScope.ARTICLES_READ, McpScope.MEDIA_READ) }.map { it.name }
            )
            server.callTool(tokens.access, "article_create", "title" to "T", "slug" to "t").isError shouldBe true
            server.articles.articleRepository
                .findAll()
                .shouldBeEmpty()
        }

        "nobody without a valid token can call a tool" {
            ALLOWED_TOOLS.forEach { name ->
                withClue(name) {
                    listOf(null, "wrong-token").forEach { server.rpc(it, "tools/call", mapOf("name" to name)).status shouldBe 401 }
                }
            }
        }

        "each tool stands for an existing page of the administration" {
            // Reason: a rule for a path that does not exist any more would not follow a change of the real one.
            val sources = File("src/main/kotlin")
                .walk()
                .filter { it.name.endsWith("Controller.kt") }
                .map { it.readText() }
                .toList()
            val paths = sources.flatMap { source ->
                val base = Regex("""@RequestMapping\((?:value = )?\[?"([^"]*)"""")
                    .find(source)
                    ?.groupValues
                    ?.get(1)
                    .orEmpty()
                Regex("""@(Get|Post)Mapping(?:\((?:value = )?\[?"([^"]*)")?""").findAll(source).map { match ->
                    match.groupValues[1].uppercase() to (base + match.groupValues[2]).replace(Regex("\\{[^}]*}"), "id").trimEnd('/')
                }
            }
            tools.filter { (it.adminRequest.method.name() to it.adminRequest.path) !in paths }.map { "${it.name} ${it.adminRequest}" }.shouldBeEmpty()
        }

        "the normal administration is not changed by the server" {
            server.call(get("/admin/users")).redirectedUrl.orEmpty() shouldContain "/login"
            server.call(get("/admin/users").session(server.session("redactor"))).status shouldBe 403
            // Not mapped in the test, but the rules let the administrator in
            server.call(get("/admin/users").session(server.session("admin"))).status shouldBe 404
        }
    }) {
    private companion object {
        val ALLOWED_TOOLS = listOf(
            "article_list",
            "article_get",
            "article_history_list",
            "article_history_get",
            "article_create",
            "article_update",
            "media_list",
            "media_upload",
            "localisation_list",
            "localisation_create",
            "localisation_update",
            "product_list",
            "product_create",
            "product_update",
            "product_faq_list",
            "product_faq_create",
            "product_faq_update",
            "product_testimonial_list",
            "product_testimonial_create",
            "product_testimonial_update",
            "course_list",
            "course_create",
            "course_update",
            "email_template_list",
            "email_template_create",
            "email_template_update",
            "email_workflow_list",
            "email_workflow_create",
            "email_workflow_update"
        )
        val REDACTOR_TOOLS = listOf("article_list", "article_get", "article_create", "article_update")
    }
}
