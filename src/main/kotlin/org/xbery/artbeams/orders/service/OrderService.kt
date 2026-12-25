package org.xbery.artbeams.orders.service

import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.overview.ResultPage
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.OrderInfo
import org.xbery.artbeams.orders.domain.OrderItem
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.domain.PaymentConfirmationResult
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.products.domain.Product
import java.time.Instant

/**
 * @author Radek Beran
 */
interface OrderService {
    fun generateOrderNumber(): String

    /**
     * Creates order of one product.
     * @param paymentMethod how the order is (or will be) paid
     */
    fun createOrderOfProduct(
        userId: String,
        product: Product,
        orderNumber: String,
        orderState: OrderState,
        paymentMethod: PaymentMethod
    ): Order

    fun createOrder(order: Order): Order

    fun findOrders(): List<OrderInfo>

    fun findOrders(pagination: Pagination): ResultPage<OrderInfo>

    fun searchOrders(searchTerm: String?, stateFilter: String?, pagination: Pagination): ResultPage<OrderInfo>

    fun findOrdersByUserId(userId: String): List<OrderInfo>

    fun findOrder(orderId: String): OrderInfo

    fun requireByOrderNumber(orderNumber: String): Order

    fun findByOrderNumber(orderNumber: String): Order?

    fun requireByOrderId(orderId: String): Order

    /**
     * Confirms payment of an order and records the payment method. Idempotent: only the first confirmation of a payable order
     * marks it as paid and schedules the steps that follow (e-mails, mailing groups, e-mail workflows) in the background.
     * Repeated confirmations return [PaymentConfirmationResult.ALREADY_PAID] and change nothing.
     */
    fun confirmPayment(orderId: String, paymentMethod: PaymentMethod): PaymentConfirmationResult

    /**
     * Updates state of the order (administration). Changing state to [OrderState.PAID] confirms the payment
     * with [PaymentMethod.ADMIN_MANUAL] when the order is not paid yet.
     */
    fun updateOrderState(orderId: String, state: OrderState): Boolean

    /**
     * Marks an order as refunded only when it is still in a post-payment state.
     * This is deliberately separate from generic state changes so a refund cannot
     * be overwritten by a stale administrative update.
     */
    fun markOrderRefunded(orderId: String): Boolean

    fun updateOrderNotes(orderId: String, notes: String): Boolean

    fun deleteOrder(orderId: String): Boolean

    fun findOrderItemsOfUserAndProduct(userId: String, productId: String): List<OrderItem>

    /**
     * Updates downloaded time of order item.
     * @param orderItemId
     * @param downloaded downloaded time
     * @return
     */
    fun updateOrderItemDownloaded(orderItemId: String, downloaded: Instant?): OrderItem
}
