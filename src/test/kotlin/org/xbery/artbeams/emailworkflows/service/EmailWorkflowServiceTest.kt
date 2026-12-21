package org.xbery.artbeams.emailworkflows.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.emailtemplates.domain.EmailTemplate
import org.xbery.artbeams.emailtemplates.repository.EmailTemplateRepository
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflow
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowInput
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowStepInput
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowTrigger
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowRepository
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService
import java.time.LocalTime
import java.time.ZoneId

class EmailWorkflowServiceTest :
    StringSpec({
        fun input(
            steps: List<EmailWorkflowStepInput> = listOf(EmailWorkflowStepInput("template-1", 1, "09:00", 0)),
            timeZone: String = "Europe/Prague",
            trigger: String = "DOWNLOAD"
        ) = EmailWorkflowInput("product-1", " Series ", true, trigger, timeZone, steps)

        class Fixture {
            val workflows = mockk<EmailWorkflowRepository>()
            val templates = mockk<EmailTemplateRepository>()
            val products = mockk<ProductService>()
            val service = EmailWorkflowService(workflows, templates, products)

            init {
                every { products.findProducts() } returns listOf(mockk<Product> { every { id } returns "product-1" })
                every { templates.findById("template-1") } returns
                    EmailTemplate(AssetAttributes.EMPTY, "tips", "Tips", "<p>ok</p>", false)
                every { templates.findById("system-template") } returns
                    EmailTemplate(AssetAttributes.EMPTY, "receipt", "Receipt", "<p>ok</p>", true)
                every { workflows.save(any()) } answers { firstArg() }
            }
        }

        "creates a download series with fixed time steps" {
            val f = Fixture()
            val saved = slot<EmailWorkflow>()
            every { f.workflows.save(capture(saved)) } answers { firstArg() }

            f.service.create(
                input(
                    listOf(
                        EmailWorkflowStepInput("template-1", 0, "", 0),
                        EmailWorkflowStepInput("template-1", 3, "09:30:00", 0)
                    )
                ),
                "admin"
            )

            saved.captured.name shouldBe "Series"
            saved.captured.trigger shouldBe EmailWorkflowTrigger.DOWNLOAD
            saved.captured.timeZone shouldBe ZoneId.of("Europe/Prague")
            saved.captured.steps.map { Triple(it.order, it.delayDays, it.sendTime) } shouldBe listOf(
                Triple(0, 0, null),
                Triple(1, 3, LocalTime.of(9, 30))
            )
        }

        "rejects a system template in a product workflow" {
            val f = Fixture()

            shouldThrow<IllegalArgumentException> {
                f.service.create(input(listOf(EmailWorkflowStepInput("system-template", 0, "", 0))), "admin")
            }

            verify(exactly = 0) { f.workflows.save(any()) }
        }

        "rejects a delay longer than one year" {
            val f = Fixture()

            shouldThrow<IllegalArgumentException> {
                f.service.create(input(listOf(EmailWorkflowStepInput("template-1", 0, "", 525_601))), "admin")
            }
        }

        "rejects an unknown time zone" {
            val f = Fixture()

            val exception = shouldThrow<IllegalArgumentException> { f.service.create(input(timeZone = "Mars/Olympus"), "admin") }

            exception.message shouldContain "Time zone"
        }

        "rejects an invalid send time" {
            val f = Fixture()

            shouldThrow<IllegalArgumentException> {
                f.service.create(input(listOf(EmailWorkflowStepInput("template-1", 0, "25:00", 0))), "admin")
            }
        }

        "rejects minutes combined with a fixed send time" {
            val f = Fixture()

            shouldThrow<IllegalArgumentException> {
                f.service.create(input(listOf(EmailWorkflowStepInput("template-1", 0, "09:00", 15))), "admin")
            }
        }

        "rejects days after trigger out of range" {
            val f = Fixture()

            shouldThrow<IllegalArgumentException> {
                f.service.create(input(listOf(EmailWorkflowStepInput("template-1", 3651, "09:00", 0))), "admin")
            }
        }

        "rejects an unknown trigger and an empty step list" {
            val f = Fixture()

            shouldThrow<IllegalArgumentException> { f.service.create(input(trigger = "PURCHASE"), "admin") }
            shouldThrow<IllegalArgumentException> { f.service.create(input(steps = emptyList()), "admin") }
        }
    })
