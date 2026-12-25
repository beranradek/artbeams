package org.xbery.artbeams.emailworkflows.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.tasks.domain.BackgroundTask
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskOwner
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskStatus
import org.xbery.artbeams.common.tasks.service.BackgroundTaskService
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesStart
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesTasks
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflow
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowConsentBasis
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowRun
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowStep
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowTrigger
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowDeliveryRepository
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowRepository
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowRunRepository
import org.xbery.artbeams.userproducts.repository.UserProductRepository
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
            val userProducts = mockk<UserProductRepository>()
            val tasks = mockk<BackgroundTaskService>(relaxed = true)
            val service = EmailWorkflowTriggerService(workflows, runs, deliveries, userProducts, tasks, Clock.fixed(now, ZoneOffset.UTC))

            init {
                every { deliveries.append(any(), any(), any(), any(), any(), any()) } answers { "delivery-of-${secondArg<String>()}" }
                every { runs.createIfAbsent(any(), any()) } returns true
                every { userProducts.lockPaidOrderOfItem(any()) } returns true
                every { workflows.hasActiveWorkflow(any(), any()) } answers {
                    workflows.findActiveWorkflowsForProduct(firstArg(), secondArg()).isNotEmpty()
                }
                every { userProducts.lockFirstEligibleOrderItemId(any(), any()) } answers {
                    userProducts.findFirstEligibleOrderItemId(firstArg(), secondArg())
                }
            }

            /** Requests the start as a download does and performs the added tasks. */
            fun download(userId: String, paidProduct: Boolean) {
                val requested = mutableListOf<EmailSeriesStart>()
                every { tasks.restart(EmailSeriesTasks.START, any(), any(), any()) } answers {
                    requested.add(EmailSeriesStart.of(startTask(secondArg(), thirdArg())))
                }
                service.scheduleForDownload(userId, "product-1", paidProduct)
                requested.forEach { service.start(it) shouldBe true }
            }

            private fun startTask(key: String, owner: BackgroundTaskOwner) = BackgroundTask(
                "task-1",
                EmailSeriesTasks.START.name,
                key,
                owner,
                BackgroundTaskStatus.PENDING,
                1,
                Instant.EPOCH,
                null,
                null,
                null
            )

            /** Simulates the unique run key (workflow_id, acquisition_id) of the database. */
            fun inMemoryRuns(): MutableList<EmailWorkflowRun> {
                val created = mutableListOf<EmailWorkflowRun>()
                every { runs.createIfAbsent(any(), any()) } answers {
                    val run = firstArg<EmailWorkflowRun>()
                    val absent = created.none { it.workflowId == run.workflowId && it.triggerKey == run.triggerKey }
                    if (absent) created.add(run)
                    absent
                }
                return created
            }
        }

        "creates durable deliveries only for a newly started acquisition run" {
            val f = Fixture()
            every { f.workflows.findActiveWorkflowsForProduct("product-1", EmailWorkflowTrigger.ACQUISITION) } returns
                listOf(workflow(EmailWorkflowTrigger.ACQUISITION, EmailWorkflowStep("step-1", "template-1", 0, 60)))
            every { f.runs.createIfAbsent(any(), any()) } returns true

            f.service.start(
                EmailSeriesStart(EmailWorkflowTrigger.ACQUISITION, EmailWorkflowConsentBasis.NEWS, "user-1", "product-1", "order-item-1")
            )

            verify {
                f.runs.createIfAbsent(
                    match<EmailWorkflowRun> {
                        it.workflowId == "workflow-1" && it.triggerKey == "order-item-1" && it.consentBasis == EmailWorkflowConsentBasis.NEWS
                    },
                    Instant.EPOCH
                )
            }
            verify { f.deliveries.append(any(), "step-1", "template-1", Instant.parse("1970-01-01T01:00:00Z"), null, prague) }
            verify {
                f.tasks.addOrReopen(
                    EmailSeriesTasks.DELIVERY,
                    "delivery-of-step-1",
                    match { it.type == "EMAIL_SERIES_RUN" },
                    Instant.parse("1970-01-01T01:00:00Z")
                )
            }
        }

        "download of a free product starts a series once per user with fixed time steps" {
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

            f.download("user-1", paidProduct = false)

            run.captured.triggerKey shouldBe "user-1"
            run.captured.consentBasis shouldBe EmailWorkflowConsentBasis.NEWS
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

            f.download("user-1", paidProduct = false)

            verify(exactly = 0) { f.deliveries.append(any(), any(), any(), any(), any(), any()) }
        }

        "download of a product without an e-mail series does nothing" {
            val f = Fixture(downloadedAt)
            every { f.workflows.findActiveWorkflowsForProduct("product-1", EmailWorkflowTrigger.DOWNLOAD) } returns emptyList()

            f.download("user-1", paidProduct = false)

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

            f.download("user-1", paidProduct = false)
            f.download("user-2", paidProduct = false)

            tokens.distinct().size shouldBe 2
        }

        "paid order acquisition starts a run on the purchase basis" {
            val f = Fixture()
            every { f.workflows.findActiveWorkflowsForProduct("product-1", EmailWorkflowTrigger.ACQUISITION) } returns
                listOf(workflow(EmailWorkflowTrigger.ACQUISITION, EmailWorkflowStep("step-1", "template-1", 0, 0)))
            val created = f.inMemoryRuns()

            f.service.startForAcquisition("user-1", "product-1", "order-item-1")

            created.single().consentBasis shouldBe EmailWorkflowConsentBasis.PURCHASE
        }

        "download of a paid product starts a series per paid order item on the purchase basis" {
            val f = Fixture(downloadedAt)
            every { f.workflows.findActiveWorkflowsForProduct("product-1", EmailWorkflowTrigger.DOWNLOAD) } returns
                listOf(workflow(EmailWorkflowTrigger.DOWNLOAD, EmailWorkflowStep("step-1", "template-1", 0, 0)))
            every { f.userProducts.findFirstEligibleOrderItemId("user-1", "product-1") } returns "paid-item-1"
            val created = f.inMemoryRuns()

            f.download("user-1", paidProduct = true)
            f.download("user-1", paidProduct = true)

            created.single().triggerKey shouldBe "paid-item-1"
            created.single().consentBasis shouldBe EmailWorkflowConsentBasis.PURCHASE
            verify(exactly = 1) { f.deliveries.append(any(), "step-1", "template-1", any(), any(), any()) }
        }

        "new purchase after a refund starts the series again, further downloads do not" {
            val f = Fixture(downloadedAt)
            every { f.workflows.findActiveWorkflowsForProduct("product-1", EmailWorkflowTrigger.DOWNLOAD) } returns
                listOf(workflow(EmailWorkflowTrigger.DOWNLOAD, EmailWorkflowStep("step-1", "template-1", 0, 0)))
            val created = f.inMemoryRuns()
            // first purchase, then it is refunded and the customer buys the product again
            every { f.userProducts.findFirstEligibleOrderItemId("user-1", "product-1") } returnsMany
                listOf("paid-item-1", "paid-item-1", "paid-item-2", "paid-item-2", "paid-item-2", "paid-item-2")

            f.download("user-1", paidProduct = true)
            f.download("user-1", paidProduct = true)
            f.download("user-1", paidProduct = true)

            created.map { it.triggerKey } shouldBe listOf("paid-item-1", "paid-item-2")
            verify(exactly = 2) { f.deliveries.append(any(), any(), any(), any(), any(), any()) }
        }

        "download of a paid product without a paid order starts no series" {
            val f = Fixture(downloadedAt)
            every { f.workflows.findActiveWorkflowsForProduct("product-1", EmailWorkflowTrigger.DOWNLOAD) } returns
                listOf(workflow(EmailWorkflowTrigger.DOWNLOAD, EmailWorkflowStep("step-1", "template-1", 0, 0)))
            every { f.userProducts.findFirstEligibleOrderItemId("user-1", "product-1") } returns null

            f.download("user-1", paidProduct = true)

            verify(exactly = 0) { f.runs.createIfAbsent(any(), any()) }
        }

        "purchase refunded before the start of the series starts nothing" {
            val f = Fixture(downloadedAt)
            every { f.userProducts.findFirstEligibleOrderItemId("user-1", "product-1") } returns null

            f.service.start(
                EmailSeriesStart(EmailWorkflowTrigger.DOWNLOAD, EmailWorkflowConsentBasis.PURCHASE, "user-1", "product-1", "paid-item-1")
            ) shouldBe false

            verify(exactly = 0) { f.runs.createIfAbsent(any(), any()) }
        }

        "confirmed free product requests the acquisition series" {
            val f = Fixture()
            every { f.workflows.findActiveWorkflowsForProduct("product-1", EmailWorkflowTrigger.ACQUISITION) } returns
                listOf(workflow(EmailWorkflowTrigger.ACQUISITION, EmailWorkflowStep("step-1", "template-1", 0, 0)))

            f.service.scheduleForFreeAcquisition("user-1", "product-1", "order-item-1")

            verify(exactly = 1) {
                f.tasks.restart(
                    EmailSeriesTasks.START,
                    "ACQUISITION:NEWS:product-1:order-item-1",
                    BackgroundTaskOwner("USER", "user-1"),
                    Instant.EPOCH
                )
            }
            verify(exactly = 0) { f.runs.createIfAbsent(any(), any()) }
        }
    })
