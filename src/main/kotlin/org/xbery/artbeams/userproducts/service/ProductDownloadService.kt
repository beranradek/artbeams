package org.xbery.artbeams.userproducts.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.xbery.artbeams.emailworkflows.service.EmailWorkflowTriggerService
import org.xbery.artbeams.orders.domain.OrderItem
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.products.domain.Product
import java.time.Clock

/**
 * Records that a customer got a product. The request to start the e-mail series is stored in the same transaction, so it cannot be lost;
 * the series itself is started in the background.
 */
@Service
class ProductDownloadService(
    private val orderService: OrderService,
    private val emailWorkflowTriggerService: EmailWorkflowTriggerService,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    /** @param markShipped true when the download completes the order (free products) */
    @Transactional
    fun recordDownload(userId: String, product: Product, orderItem: OrderItem, markShipped: Boolean) {
        orderService.updateOrderItemDownloaded(orderItem.id, clock.instant())
        if (markShipped) {
            markShipped(orderItem.orderId, product)
        }
        emailWorkflowTriggerService.scheduleForDownload(userId, product.id, paidProduct = !product.priceRegular.isZero())
    }

    /** Records that a free product was sent to the customer after the subscription was confirmed. */
    @Transactional
    fun recordFreeProductSent(userId: String, product: Product) {
        val item = orderService.findOrderItemsOfUserAndProduct(userId, product.id).maxByOrNull { it.common.created } ?: return
        emailWorkflowTriggerService.scheduleForFreeAcquisition(userId, product.id, item.id)
        markShipped(item.orderId, product)
    }

    private fun markShipped(orderId: String, product: Product) {
        orderService.updateOrderState(orderId, OrderState.SHIPPED)
        logger.info("Order {} state updated to SHIPPED, the user got product {}", orderId, product.slug)
    }
}
