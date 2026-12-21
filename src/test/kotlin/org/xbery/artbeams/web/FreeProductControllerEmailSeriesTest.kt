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
import java.math.BigDecimal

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

        "download of a free product starts the e-mail series on the NEWS consent basis" {
            val trigger = mockk<EmailWorkflowTriggerService>(relaxed = true)

            controller(trigger).startEmailSeriesAfterDownload(product, user)

            verify(exactly = 1) { trigger.startForDownload("user-1", "product-1", false) }
        }

        "download of a paid product starts the e-mail series on the purchase basis" {
            val trigger = mockk<EmailWorkflowTriggerService>(relaxed = true)
            val paidProduct = product.copy(priceRegular = Price(BigDecimal("490"), "CZK"))

            controller(trigger).startEmailSeriesAfterDownload(paidProduct, user)

            verify(exactly = 1) { trigger.startForDownload("user-1", "product-1", true) }
        }

        "failure of the e-mail series does not break the download" {
            val trigger = mockk<EmailWorkflowTriggerService>()
            every { trigger.startForDownload(any(), any(), any()) } throws IllegalStateException("DB down")

            controller(trigger).startEmailSeriesAfterDownload(product, user)
        }
    })
