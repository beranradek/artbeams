package org.xbery.artbeams.emailworkflows.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.xbery.artbeams.common.tasks.service.BackgroundTaskService
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesTasks
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowRunInfo
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowDeliveryRepository
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowRunRepository
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class EmailWorkflowRunServiceTest :
    StringSpec({
        val token = "TOKEN0123456789abcdefghijABCDEFGHIJ0123456"

        class Fixture {
            val runs = mockk<EmailWorkflowRunRepository>()
            val deliveries = mockk<EmailWorkflowDeliveryRepository>(relaxed = true)
            val tasks = mockk<BackgroundTaskService>(relaxed = true)
            val service = EmailWorkflowRunService(runs, deliveries, tasks, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))
        }

        "unsubscribe cancels the run and all its remaining deliveries" {
            val f = Fixture()
            every { f.runs.findByUnsubscribeToken(token) } returns EmailWorkflowRunInfo("run-1", "Spánek", false)
            every { f.runs.cancel("run-1", Instant.EPOCH, "Unsubscribed by recipient") } returns true

            f.service.unsubscribe(token) shouldBe EmailWorkflowRunInfo("run-1", "Spánek", true)

            verify(exactly = 1) { f.deliveries.cancelPendingOfRun("run-1", Instant.EPOCH, "Unsubscribed by recipient") }
            verify(exactly = 1) { f.tasks.cancelByOwner(EmailSeriesTasks.ownerOfRun("run-1"), "Unsubscribed by recipient") }
        }

        "repeated unsubscribe changes nothing" {
            val f = Fixture()
            every { f.runs.findByUnsubscribeToken(token) } returns EmailWorkflowRunInfo("run-1", "Spánek", true)

            f.service.unsubscribe(token) shouldBe EmailWorkflowRunInfo("run-1", "Spánek", true)

            verify(exactly = 0) { f.runs.cancel(any(), any(), any()) }
            verify(exactly = 0) { f.deliveries.cancelPendingOfRun(any(), any(), any()) }
        }

        "unknown token returns null" {
            val f = Fixture()
            every { f.runs.findByUnsubscribeToken(token) } returns null

            f.service.unsubscribe(token) shouldBe null
        }

        "malformed token is rejected without a database query" {
            val f = Fixture()

            f.service.unsubscribe("short") shouldBe null
            f.service.findByUnsubscribeToken("x".repeat(65)) shouldBe null
            f.service.findByUnsubscribeToken("abc'; DROP TABLE x;--abcdefghijk") shouldBe null

            verify(exactly = 0) { f.runs.findByUnsubscribeToken(any()) }
        }

        "a run cancelled concurrently does not cancel deliveries twice" {
            val f = Fixture()
            every { f.runs.findByUnsubscribeToken(token) } returns EmailWorkflowRunInfo("run-1", "Spánek", false)
            every { f.runs.cancel("run-1", any(), any()) } returns false

            f.service.unsubscribe(token)

            verify(exactly = 0) { f.deliveries.cancelPendingOfRun(any(), any(), any()) }
        }

        "cancels all active runs of the user and product" {
            val f = Fixture()
            every { f.runs.findActiveRunIds("user-1", "product-1") } returns listOf("run-1", "run-2")
            every { f.runs.cancel(any(), any(), any()) } returns true

            f.service.cancelForUserAndProduct("user-1", "product-1", "Order refunded") shouldBe 2

            verify { f.deliveries.cancelPendingOfRun("run-1", Instant.EPOCH, "Order refunded") }
            verify { f.deliveries.cancelPendingOfRun("run-2", Instant.EPOCH, "Order refunded") }
        }
    })
