package org.xbery.artbeams.emailworkflows.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflow
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowRun
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowStep
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowTrigger
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowDeliveryRepository
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowRepository
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowRunRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

class EmailWorkflowTriggerServiceTest :
    StringSpec({
        val prague = ZoneId.of("Europe/Prague")
        val downloadedAt = Instant.parse("2026-12-21T14:00:00Z") // 15:00 CET

        fun workflow(trigger: EmailWorkflowTrigger, vararg steps: EmailWorkflowStep) =
            EmailWorkflow(AssetAttributes.EMPTY.copy(id = "workflow-1"), "product-1", "Series", true, steps.toList(), trigger, prague)

        class Fixture(
            now: Instant = Instant.EPOCH
        ) {
            val workflows = mockk<EmailWorkflowRepository>()
            val runs = mockk<EmailWorkflowRunRepository>()
            val deliveries = mockk<EmailWorkflowDeliveryRepository>(relaxed = true)
            val service = EmailWorkflowTriggerService(workflows, runs, deliveries, Clock.fixed(now, ZoneOffset.UTC))
        }

        "creates durable deliveries only for a newly started acquisition run" {
            val f = Fixture()
            every { f.workflows.findActiveWorkflowsForProduct("product-1", EmailWorkflowTrigger.ACQUISITION) } returns
                listOf(workflow(EmailWorkflowTrigger.ACQUISITION, EmailWorkflowStep("step-1", "template-1", 0, 60)))
            every { f.runs.createIfAbsent(any(), any()) } returns true

            f.service.startForAcquisition("user-1", "product-1", "order-item-1")

            verify {
                f.runs.createIfAbsent(
                    match<EmailWorkflowRun> { it.workflowId == "workflow-1" && it.triggerKey == "order-item-1" },
                    Instant.EPOCH
                )
            }
            verify { f.deliveries.append(any(), "step-1", "template-1", Instant.parse("1970-01-01T01:00:00Z"), null, prague) }
        }

        "download starts a series once per user with fixed time steps" {
            val f = Fixture(downloadedAt)
            val run = slot<EmailWorkflowRun>()
            every { f.workflows.findActiveWorkflowsForProduct("product-1", EmailWorkflowTrigger.DOWNLOAD) } returns listOf(
                workflow(
                    EmailWorkflowTrigger.DOWNLOAD,
                    EmailWorkflowStep("step-1", "template-1", 0, 0, 0, null),
                    EmailWorkflowStep("step-2", "template-2", 1, 0, 0, LocalTime.of(9, 0)),
                    EmailWorkflowStep("step-3", "template-3", 2, 0, 7, LocalTime.of(9, 0))
                )
            )
            every { f.runs.createIfAbsent(capture(run), downloadedAt) } returns true

            f.service.startForDownload("user-1", "product-1")

            run.captured.triggerKey shouldBe "user-1"
            run.captured.userId shouldBe "user-1"
            run.captured.unsubscribeToken.length shouldBe EmailWorkflowTriggerService.UNSUBSCRIBE_TOKEN_LENGTH
            verify { f.deliveries.append(run.captured.id, "step-1", "template-1", downloadedAt, null, prague) }
            verify {
                f.deliveries.append(run.captured.id, "step-2", "template-2", Instant.parse("2026-12-22T08:00:00Z"), LocalTime.of(9, 0), prague)
            }
            verify {
                f.deliveries.append(run.captured.id, "step-3", "template-3", Instant.parse("2026-12-28T08:00:00Z"), LocalTime.of(9, 0), prague)
            }
        }

        "repeated download of the same user does not enqueue deliveries again" {
            val f = Fixture(downloadedAt)
            every { f.workflows.findActiveWorkflowsForProduct("product-1", EmailWorkflowTrigger.DOWNLOAD) } returns
                listOf(workflow(EmailWorkflowTrigger.DOWNLOAD, EmailWorkflowStep("step-1", "template-1", 0, 0)))
            every { f.runs.createIfAbsent(any(), any()) } returns false

            f.service.startForDownload("user-1", "product-1")

            verify(exactly = 0) { f.deliveries.append(any(), any(), any(), any(), any(), any()) }
        }

        "download of a product without an e-mail series does nothing" {
            val f = Fixture(downloadedAt)
            every { f.workflows.findActiveWorkflowsForProduct("product-1", EmailWorkflowTrigger.DOWNLOAD) } returns emptyList()

            f.service.startForDownload("user-1", "product-1")

            verify(exactly = 0) { f.runs.createIfAbsent(any(), any()) }
        }

        "each run gets a different unsubscribe token" {
            val f = Fixture(downloadedAt)
            val tokens = mutableListOf<String>()
            every { f.workflows.findActiveWorkflowsForProduct(any(), EmailWorkflowTrigger.DOWNLOAD) } returns
                listOf(workflow(EmailWorkflowTrigger.DOWNLOAD, EmailWorkflowStep("step-1", "template-1", 0, 0)))
            every { f.runs.createIfAbsent(any(), any()) } answers {
                tokens.add(firstArg<EmailWorkflowRun>().unsubscribeToken)
                true
            }

            f.service.startForDownload("user-1", "product-1")
            f.service.startForDownload("user-2", "product-1")

            tokens.distinct().size shouldBe 2
        }
    })
