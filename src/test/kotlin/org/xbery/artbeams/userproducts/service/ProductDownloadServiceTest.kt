package org.xbery.artbeams.userproducts.service

import io.kotest.core.spec.style.StringSpec
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.emailworkflows.service.EmailWorkflowTriggerService
import org.xbery.artbeams.orders.domain.OrderItem
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class ProductDownloadServiceTest :
    StringSpec({
        val free = Product(AssetAttributes.EMPTY.copy(id = "product-1"), "p1", "title", null, null, null, null, null, null, Price.ZERO, null, null)
        val paid = free.copy(priceRegular = Price(BigDecimal("490"), "CZK"))

        fun item(id: String, orderId: String, created: Instant) = mockk<OrderItem> {
            every { this@mockk.id } returns id
            every { this@mockk.orderId } returns orderId
            every { common } returns AssetAttributes.EMPTY.copy(created = created)
        }

        class Fixture {
            val orders = mockk<OrderService>(relaxed = true)
            val trigger = mockk<EmailWorkflowTriggerService>(relaxed = true)
            val service = ProductDownloadService(orders, trigger, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))
        }

        "download of a free product completes the order and requests the free series" {
            val f = Fixture()

            f.service.recordDownload("user-1", free, item("i1", "o1", Instant.EPOCH), markShipped = true)

            verify(exactly = 1) { f.orders.updateOrderItemDownloaded("i1", Instant.EPOCH) }
            verify(exactly = 1) { f.orders.updateOrderState("o1", OrderState.SHIPPED) }
            verify(exactly = 1) { f.trigger.scheduleForDownload("user-1", "product-1", false) }
        }

        "download in the member section requests the paid series and keeps the order state" {
            val f = Fixture()

            f.service.recordDownload("user-1", paid, item("i1", "o1", Instant.EPOCH), markShipped = false)

            verify(exactly = 1) { f.trigger.scheduleForDownload("user-1", "product-1", true) }
            verify(exactly = 0) { f.orders.updateOrderState(any(), any()) }
        }

        "sent free product uses the latest order" {
            val f = Fixture()
            every { f.orders.findOrderItemsOfUserAndProduct("user-1", "product-1") } returns
                listOf(item("i1", "o1", Instant.EPOCH), item("i2", "o2", Instant.EPOCH.plusSeconds(1)))

            f.service.recordFreeProductSent("user-1", free)

            verify(exactly = 1) { f.trigger.scheduleForFreeAcquisition("user-1", "product-1", "i2") }
            verify(exactly = 1) { f.orders.updateOrderState("o2", OrderState.SHIPPED) }
        }

        "sent free product without an order changes nothing" {
            val f = Fixture()
            every { f.orders.findOrderItemsOfUserAndProduct(any(), any()) } returns emptyList()

            f.service.recordFreeProductSent("user-1", free)

            confirmVerified(f.trigger)
        }
    })
