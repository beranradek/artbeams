package org.xbery.artbeams.payments.service

import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.xbery.artbeams.orders.domain.PaymentConfirmationResult
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.payments.domain.GatewayPaymentConfirmedEvent
import org.xbery.artbeams.payments.domain.Payment
import org.xbery.artbeams.payments.domain.PaymentProvider
import org.xbery.artbeams.payments.domain.PaymentStatus
import org.xbery.artbeams.payments.domain.VerificationOutcome
import org.xbery.artbeams.payments.domain.VerificationResult
import org.xbery.artbeams.payments.gateway.IncomingNotification
import org.xbery.artbeams.payments.gateway.PaymentGatewayAuthenticationException
import org.xbery.artbeams.payments.gateway.PaymentGatewayRegistry
import org.xbery.artbeams.payments.gateway.ProviderPaymentState
import org.xbery.artbeams.payments.repository.PaymentRepository
import org.xbery.artbeams.systemevents.domain.SystemEventType
import org.xbery.artbeams.systemevents.service.SystemEventLogService
import java.time.Clock
import java.time.Instant

/**
 * Verifies payment states with the provider (server-side) and applies them idempotently.
 * The only way how a gateway payment marks an order as PAID.
 *
 * @author Radek Beran
 */
@Service
class PaymentVerificationService(
    private val gatewayRegistry: PaymentGatewayRegistry,
    private val paymentRepository: PaymentRepository,
    private val orderService: OrderService,
    private val systemEventLogService: SystemEventLogService,
    private val eventPublisher: ApplicationEventPublisher,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    /**
     * Handles a notification of the provider: authenticates it, finds our payment and verifies its state with the
     * provider. The state claimed by the notification is never used.
     * @return verification result, or null when the transaction is not known to us
     * @throws PaymentGatewayAuthenticationException for a notification that is not authentic
     * @throws org.xbery.artbeams.payments.gateway.PaymentGatewayException for other errors (provider will repeat it)
     */
    fun handleNotification(provider: PaymentProvider, notification: IncomingNotification): VerificationResult? {
        val gateway = gatewayRegistry.requireRegistered(provider)
        val reference = try {
            gateway.parseNotification(notification)
        } catch (e: PaymentGatewayAuthenticationException) {
            logger.warn("Rejected $provider notification from ${notification.remoteAddress}: ${e.message}")
            systemEventLogService.logWarn(
                ctx = null,
                eventType = SystemEventType.PAYMENT_NOTIFICATION_REJECTED,
                message = "Rejected $provider notification (invalid credentials) from ${notification.remoteAddress}"
            )
            throw e
        }
        val payment = paymentRepository.findByProviderReference(provider, reference.providerReference)
        if (payment == null) {
            logger.warn("$provider notification for unknown transaction ${reference.providerReference}")
            systemEventLogService.logWarn(
                ctx = null,
                eventType = SystemEventType.PAYMENT_NOTIFICATION_UNKNOWN_TRANSACTION,
                message = "$provider notification for unknown transaction ${reference.providerReference}"
            )
            return null
        }
        return verifyAndApply(payment)
    }

    /**
     * Gets the state of the payment from the provider and applies it:
     * the payment status changes by compare-and-set, a PAID payment confirms the order (idempotent).
     */
    fun verifyAndApply(payment: Payment): VerificationResult {
        val providerReference = requireNotNull(payment.providerReference) { "Payment ${payment.id} has no provider reference" }
        val gateway = gatewayRegistry.requireRegistered(payment.provider)
        val state = gateway.getPaymentStatus(providerReference)
        val order = orderService.requireByOrderId(payment.orderId)

        val mismatch = findMismatch(payment, order.orderNumber, state)
        if (mismatch != null) {
            logger.error("Verification of payment ${payment.id} ($providerReference) failed: $mismatch")
            systemEventLogService.logWarn(
                ctx = null,
                eventType = SystemEventType.PAYMENT_VERIFICATION_MISMATCH,
                message = "Payment $providerReference of order ${order.orderNumber} does not match: $mismatch",
                entityType = ENTITY_TYPE_ORDER,
                entityId = order.id
            )
            return VerificationResult(payment, VerificationOutcome.MISMATCH)
        }

        val now = Instant.now(clock)
        val newStatus = state.status
        val transitioned = payment.status != newStatus &&
            payment.status.canTransitionTo(newStatus) &&
            paymentRepository.compareAndSetStatus(
                paymentId = payment.id,
                newStatus = newStatus,
                userId = order.common.createdBy,
                providerStatus = state.rawStatus,
                errorReason = state.errorReason,
                method = if (newStatus == PaymentStatus.PAID) state.usedMethod else null,
                checkedTime = now
            )
        if (transitioned) {
            logger.info("Payment ${payment.id} ($providerReference) of order ${order.orderNumber}: ${payment.status} -> $newStatus")
            if (newStatus == PaymentStatus.AUTHORIZED) {
                logger.warn("Payment $providerReference is AUTHORIZED, pre-authorization is not used by checkout")
            }
        } else {
            paymentRepository.recordStatusCheck(payment.id, state.rawStatus, state.errorReason, now)
        }
        val current = paymentRepository.requireById(payment.id)

        // Reason: confirm on every verified PAID (not only on the first transition): if an earlier run changed the payment
        // but failed before the order update, a repeated notification repairs the order. confirmPayment is idempotent.
        if (newStatus != PaymentStatus.PAID || current.status != PaymentStatus.PAID) {
            return VerificationResult(current, VerificationOutcome.APPLIED)
        }
        val method = state.usedMethod ?: current.method
        return when (orderService.confirmPayment(order.id, method)) {
            PaymentConfirmationResult.CONFIRMED, PaymentConfirmationResult.CONFIRMED_WITH_PROCESSING_ERROR -> {
                eventPublisher.publishEvent(
                    GatewayPaymentConfirmedEvent(
                        orderId = order.id,
                        orderNumber = order.orderNumber,
                        paymentId = current.id,
                        provider = current.provider,
                        providerReference = providerReference,
                        method = method,
                        amount = current.amount,
                        test = current.test
                    )
                )
                VerificationResult(current, VerificationOutcome.APPLIED)
            }

            PaymentConfirmationResult.ALREADY_PAID -> {
                if (transitioned && order.state.isAfterPayment()) {
                    // Order was paid before this payment became PAID: a second payment of one order.
                    systemEventLogService.logWarn(
                        ctx = null,
                        eventType = SystemEventType.PAYMENT_DUPLICATE,
                        message = "Order ${order.orderNumber} was already paid, payment $providerReference is a duplicate to refund",
                        entityType = ENTITY_TYPE_ORDER,
                        entityId = order.id
                    )
                    VerificationResult(current, VerificationOutcome.DUPLICATE)
                } else {
                    VerificationResult(current, VerificationOutcome.APPLIED)
                }
            }

            PaymentConfirmationResult.NOT_PAYABLE -> {
                systemEventLogService.logWarn(
                    ctx = null,
                    eventType = SystemEventType.PAYMENT_NOT_PAYABLE,
                    message = "Payment $providerReference is PAID, but order ${order.orderNumber} in state ${order.state} cannot be paid",
                    entityType = ENTITY_TYPE_ORDER,
                    entityId = order.id
                )
                VerificationResult(current, VerificationOutcome.ORDER_NOT_PAYABLE)
            }
        }
    }

    private fun findMismatch(payment: Payment, orderNumber: String, state: ProviderPaymentState): String? = when {
        state.providerReference != payment.providerReference -> "transaction reference"
        state.orderNumber != orderNumber -> "order number"
        state.amount != payment.amount -> "amount ${state.amount} instead of ${payment.amount}"
        state.test != payment.test -> "test flag ${state.test} instead of ${payment.test}"
        else -> null
    }

    companion object {
        const val ENTITY_TYPE_ORDER = "ORDER"
    }
}
