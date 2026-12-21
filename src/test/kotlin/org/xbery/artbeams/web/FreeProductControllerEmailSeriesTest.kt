package org.xbery.artbeams.web

import io.kotest.core.spec.style.StringSpec
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.emailworkflows.service.EmailWorkflowTriggerService
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.users.domain.User

class FreeProductControllerEmailSeriesTest :
    StringSpec({
        val product = Product(AssetAttributes.EMPTY.copy(id = "product-1"), "p1", "title", null, null, null, null, null, null, Price.ZERO, null, null)
        val user = User(AssetAttributes.EMPTY.copy(id = "user-1"), "jana@example.com", "", "Jana", "Nova", "jana@example.com", emptyList())

        fun controller(trigger: EmailWorkflowTriggerService) = FreeProductController(
            mockk<ControllerComponents>(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            trigger,
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true)
        )

        "download starts the e-mail series of the product for the user" {
            val trigger = mockk<EmailWorkflowTriggerService>(relaxed = true)

            controller(trigger).startEmailSeriesAfterDownload(product, user)

            verify(exactly = 1) { trigger.startForDownload("user-1", "product-1") }
        }

        "failure of the e-mail series does not break the download" {
            val trigger = mockk<EmailWorkflowTriggerService>()
            every { trigger.startForDownload(any(), any()) } throws IllegalStateException("DB down")

            controller(trigger).startEmailSeriesAfterDownload(product, user)
        }
    })
