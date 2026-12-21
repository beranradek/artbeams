package org.xbery.artbeams.payments.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.activitylog.service.UserActivityLogService
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.payments.domain.MinorUnitAmount
import org.xbery.artbeams.payments.domain.Payment
import org.xbery.artbeams.payments.domain.PaymentProvider
import org.xbery.artbeams.payments.domain.PaymentStatus
import org.xbery.artbeams.payments.gateway.CreatePaymentRequest
import org.xbery.artbeams.payments.gateway.PaymentGatewayException
import org.xbery.artbeams.payments.gateway.PaymentGatewayRegistry
import org.xbery.artbeams.payments.gateway.RefundPaymentRequest
import org.xbery.artbeams.payments.gateway.ReturnUrls
import org.xbery.artbeams.payments.repository.PaymentRepository
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.systemevents.domain.SystemEventType
import org.xbery.artbeams.systemevents.service.SystemEventLogService

/**
 * Starts, refunds and cancels gateway payments of orders. Verification of states: [PaymentVerificationService].
 *
 * @author Radek Beran
 */
@Service
class PaymentService(
    private val gatewayRegistry: PaymentGatewayRegistry,
    private val paymentRepository: PaymentRepository,
    private val orderService: OrderService,
    private val systemEventLogService: SystemEventLogService,
    private val activityLogService: UserActivityLogService
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    /**
     * Creates a new payment attempt of the order at the provider of the selected method.
     * The amount is always computed from the order on the server.
     * @return payment in PENDING status with the hosted payment page URL
     * @throws IllegalArgumentException if the method is not offered or the order cannot be paid
     * @throws PaymentGatewayException if the provider failed (payment is then FAILED)
     */
    fun startPayment(
        order: Order,
        product: Product,
        method: PaymentMethod,
        customer: PaymentCustomer,
        returnUrls: ReturnUrls
    ): Payment {
        val provider = requireNotNull(gatewayRegistry.findOnlineOption(method)?.provider) {
            "Payment method $method is not offered"
        }
        val gateway = gatewayRegistry.require(provider)
        require(order.state.isPayable()) { "Order ${order.orderNumber} in state ${order.state} cannot be paid" }
        val total = requireNotNull(order.totalPrice()) { "Total price of order ${order.orderNumber} cannot be determined" }
        val amount = MinorUnitAmount.of(total)
        val userId = order.common.createdBy

        val payment = paymentRepository.create(
            Payment(
                common = AssetAttributes.EMPTY.updatedWith(userId),
                orderId = order.id,
                provider = provider,
                method = method,
                providerReference = null,
                status = PaymentStatus.CREATED,
                amount = amount,
                test = false,
                redirectUrl = null,
                providerStatus = null,
                errorReason = null,
                statusChecked = null
            )
        )
        val created = try {
            gateway.createPayment(
                CreatePaymentRequest(
                    orderId = order.id,
                    orderNumber = order.orderNumber,
                    amount = amount,
                    label = product.title,
                    productCode = product.slug,
                    method = method,
                    customerEmail = customer.email,
                    customerFullName = customer.fullName,
                    returnUrls = returnUrls
                )
            )
        } catch (e: PaymentGatewayException) {
            paymentRepository.compareAndSetStatus(payment.id, PaymentStatus.FAILED, userId, errorReason = e.code)
            logger.error("Creating $provider payment of order ${order.orderNumber} failed: ${e.message}")
            systemEventLogService.logError(
                ctx = null,
                eventType = SystemEventType.PAYMENT_CREATE_FAILED,
                message = "Creating $provider payment of order ${order.orderNumber} failed (code ${e.code})",
                throwable = e,
                entityType = PaymentVerificationService.ENTITY_TYPE_ORDER,
                entityId = order.id
            )
            throw e
        }
        paymentRepository.markCreatedAtProvider(payment.id, created.providerReference, created.redirectUrl, created.test, userId)
        paymentRepository.updateOrderPaymentReference(order.id, provider, created.providerReference)
        logger.info("Payment ${payment.id} of order ${order.orderNumber} created at $provider as ${created.providerReference}")
        return paymentRepository.requireById(payment.id)
    }

    /** Payment attempts of the order, the newest first. */
    fun findPaymentsOfOrder(orderId: String): List<Payment> = paymentRepository.findByOrderId(orderId)

    fun findByProviderReference(provider: PaymentProvider, reference: String): Payment? =
        paymentRepository.findByProviderReference(provider, reference)

    fun requirePayment(paymentId: String): Payment = paymentRepository.requireById(paymentId)

    /**
     * Refunds the full amount of a PAID payment through its gateway and marks the payment and the order as refunded.
     * @param adminUserId administrator performing the refund
     * @throws IllegalStateException if the payment or the order is not in a refundable state
     * @throws PaymentGatewayException if the provider rejected the refund (nothing is changed then)
     */
    fun refund(paymentId: String, adminUserId: String): Payment {
        val payment = paymentRepository.requireById(paymentId)
        check(payment.status == PaymentStatus.PAID) { "Only a paid payment can be refunded, payment is ${payment.status}" }
        val order = orderService.requireByOrderId(payment.orderId)
        check(order.state.isAfterPayment()) { "Order ${order.orderNumber} in state ${order.state} cannot be refunded" }
        val providerReference = requireNotNull(payment.providerReference)
        val gateway = gatewayRegistry.requireRegistered(payment.provider)
        try {
            gateway.refund(RefundPaymentRequest(providerReference, payment.amount, order.orderNumber, payment.test))
        } catch (e: PaymentGatewayException) {
            systemEventLogService.logError(
                ctx = null,
                eventType = SystemEventType.PAYMENT_REFUND_FAILED,
                message = "Refund of payment $providerReference of order ${order.orderNumber} failed (code ${e.code})",
                throwable = e,
                entityType = PaymentVerificationService.ENTITY_TYPE_ORDER,
                entityId = order.id,
                userId = adminUserId
            )
            throw e
        }
        paymentRepository.compareAndSetStatus(payment.id, PaymentStatus.REFUNDED, adminUserId)
        if (!orderService.markOrderRefunded(order.id)) {
            logger.warn("Order ${order.orderNumber} was not marked as refunded (state changed meanwhile)")
        }
        try {
            activityLogService.logActivity(
                userId = order.common.createdBy,
                actionType = ActionType.PAYMENT_REFUNDED,
                entityType = EntityType.ORDER,
                entityId = order.id,
                details = "Order number: ${order.orderNumber}, payment: $providerReference, refunded by admin $adminUserId"
            )
        } catch (e: Exception) {
            logger.error("Failed to log refund activity for order ${order.id}", e)
        }
        logger.info("Payment $providerReference of order ${order.orderNumber} was refunded by $adminUserId")
        return paymentRepository.requireById(payment.id)
    }

    /**
     * Cancels payment attempts of the order which are still PENDING (best effort; the provider may reject cancel
     * when the payment was paid meanwhile - such payment is then verified by its notification).
     */
    fun cancelPendingPayments(orderId: String, userId: String) {
        paymentRepository.findByOrderId(orderId).filter { it.status == PaymentStatus.PENDING }.forEach { payment ->
            val reference = payment.providerReference ?: return@forEach
            try {
                gatewayRegistry.requireRegistered(payment.provider).cancelPayment(reference)
                paymentRepository.compareAndSetStatus(payment.id, PaymentStatus.CANCELLED, userId, providerStatus = "CANCELLED")
                logger.info("Pending payment $reference of order $orderId was cancelled")
            } catch (e: PaymentGatewayException) {
                logger.warn("Pending payment $reference of order $orderId could not be cancelled: ${e.message}")
            }
        }
    }

}

/**
 * Customer data sent to the payment provider.
 */
data class PaymentCustomer(
    val email: String,
    val fullName: String
) {
    override fun toString(): String = "PaymentCustomer(***)"
}
