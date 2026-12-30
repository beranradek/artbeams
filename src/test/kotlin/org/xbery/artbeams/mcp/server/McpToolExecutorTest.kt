package org.xbery.artbeams.mcp.server

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.activitylog.service.UserActivityLogService
import org.xbery.artbeams.articles.ArticleTestServices
import org.xbery.artbeams.mcp.access.domain.McpScope
import org.xbery.artbeams.mcp.config.McpProperties
import org.xbery.artbeams.mcp.oauth.AgentPrincipal
import java.time.Clock

class McpToolExecutorTest :
    StringSpec({
        val permissions = mockk<AdminPermissions>()
        val activityLog = mockk<UserActivityLogService>(relaxed = true)
        var changes = 0
        var failure: Exception? = null

        val read = ReadTool("article_list", "t", "d", McpScope.ARTICLES_READ, AdminRequests.ARTICLES, ToolInput {}) { "data" }
        val change = ChangeTool("article_create", "t", "d", McpScope.ARTICLES_WRITE, AdminRequests.ARTICLE_SAVE, ToolInput {}) {
            failure?.let { throw it }
            changes++
            ChangeResult(ChangedObject(ActionType.CONTENT_CREATED, EntityType.ARTICLE, "a1"), mapOf("id" to "a1"))
        }

        fun executor(limits: McpProperties.Limits = McpProperties.Limits()) =
            McpToolExecutor(permissions, McpRateLimiter(McpProperties(limits = limits)), McpAudit(activityLog), Clock.systemUTC())

        fun agent(userId: String = "u1", scopes: Set<McpScope> = McpScope.entries.toSet()) =
            AgentPrincipal(ArticleTestServices.user(userId), scopes, "Test agent", emptyMap())

        beforeTest {
            clearMocks(activityLog)
            every { permissions.isAllowed(any(), any()) } returns true
            changes = 0
            failure = null
        }

        "a change over the limit is not done, limits are for one user and reading goes on" {
            val executor = executor(McpProperties.Limits(changesPerMinute = 2))
            repeat(2) { executor.execute(change, agent(), emptyMap()).isError shouldBe false }
            val refused = executor.execute(change, agent(), emptyMap())
            refused.isError shouldBe true
            refused.data["error"].toString() shouldContain "limit of 2 changes in a minute"
            changes shouldBe 2

            executor.execute(read, agent(), emptyMap()).isError shouldBe false
            executor.execute(change, agent("u2"), emptyMap()).isError shouldBe false
        }

        "all calls have a limit, also those that are refused" {
            every { permissions.isAllowed(any(), any()) } returns false
            val executor = executor(McpProperties.Limits(callsPerMinute = 3))
            repeat(3) { executor.execute(read, agent(), emptyMap()).data["error"].toString() shouldContain "no permission" }
            executor.execute(read, agent(), emptyMap()).data["error"].toString() shouldContain "limit of 3 calls"
        }

        "a tool without a scope or a permission does not run" {
            executor().execute(change, agent(scopes = setOf(McpScope.ARTICLES_READ)), emptyMap()).isError shouldBe true
            every { permissions.isAllowed(any(), any()) } returns false
            executor().execute(change, agent(), emptyMap()).isError shouldBe true
            changes shouldBe 0
            verify(exactly = 0) { activityLog.logActivity(any(), any(), any(), any(), any(), any(), any(), any()) }
        }

        "a change is recorded with the marker of the agent, and a missing record is reported" {
            executor().execute(change, agent(), emptyMap())
            verify(exactly = 1) {
                activityLog.logActivity(
                    userId = "u1",
                    actionType = ActionType.CONTENT_CREATED,
                    entityType = EntityType.ARTICLE,
                    entityId = "a1",
                    details = "tool=article_create client=Test agent",
                    impersonator = "agent"
                )
            }
            every { activityLog.logActivity(any(), any(), any(), any(), any(), any(), any(), any()) } throws IllegalStateException("db")
            val result = executor().execute(change, agent(), emptyMap())
            result.isError shouldBe false
            result.data["warning"].toString() shouldContain "record for audit was not"
        }

        "messages of errors have no addresses of people and no internal details" {
            failure = IllegalArgumentException("User jana@example.com is wrong")
            executor().execute(change, agent(), emptyMap()).data["error"].toString() shouldNotContain "jana@example.com"
            failure = NullPointerException("org.xbery.Secret")
            val error = executor().execute(change, agent(), emptyMap()).data["error"].toString()
            error shouldContain "The operation failed"
            error shouldNotContain "Secret"
        }

        "uploads have limits of number and volume" {
            val limiter = McpRateLimiter(McpProperties(limits = McpProperties.Limits(uploadsPerHour = 3, uploadMegabytesPerHour = 5)))
            val fourMegabytes = 4 * 1024 * 1024

            fun isRefused(bytes: Int) = runCatching { limiter.countUpload("u1", bytes) }.exceptionOrNull() is RateLimitException
            isRefused(fourMegabytes) shouldBe false
            isRefused(fourMegabytes) shouldBe true
            isRefused(1000) shouldBe false
            isRefused(1000) shouldBe true
        }
    })
