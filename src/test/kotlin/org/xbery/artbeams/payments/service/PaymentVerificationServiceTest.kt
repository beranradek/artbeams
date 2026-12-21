package org.xbery.artbeams.payments.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.context.ApplicationEventPublisher
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.domain.PaymentConfirmationResult
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.payments.domain.GatewayPaymentConfirmedEvent
import org.xbery.artbeams.payments.domain.MinorUnitAmount
import org.xbery.artbeams.payments.domain.Payment
import org.xbery.artbeams.payments.domain.PaymentProvider
import org.xbery.artbeams.payments.domain.PaymentStatus
import org.xbery.artbeams.payments.domain.VerificationOutcome
import org.xbery.artbeams.payments.gateway.IncomingNotification
import org.xbery.artbeams.payments.gateway.NotificationReference
import org.xbery.artbeams.payments.gateway.PaymentGateway
import org.xbery.artbeams.payments.gateway.PaymentGatewayAuthenticationException
import org.xbery.artbeams.payments.gateway.PaymentGatewayRegistry
import org.xbery.artbeams.payments.gateway.PaymentGatewayTimeoutException
import org.xbery.artbeams.payments.repository.PaymentRepository
import org.xbery.artbeams.payments.service.PaymentTestFixtures.ORDER_ID
import org.xbery.artbeams.payments.service.PaymentTestFixtures.TRANS_ID
import org.xbery.artbeams.payments.service.PaymentTestFixtures.order
import org.xbery.artbeams.payments.service.PaymentTestFixtures.payment
import org.xbery.artbeams.payments.service.PaymentTestFixtures.state
import org.xbery.artbeams.systemevents.domain.SystemEventType
import org.xbery.artbeams.systemevents.service.SystemEventLogService
import java.time.Clock

class PaymentVerificationServiceTest :
    FunSpec({
        val gateway = mockk<PaymentGateway>()
        val registry = mockk<PaymentGatewayRegistry>()
        val repository = mockk<PaymentRepository>()
        val orderService = mockk<OrderService>()
        val systemEvents = mockk<SystemEventLogService>(relaxed = true)
        val publisher = mockk<ApplicationEventPublisher>(relaxed = true)
        val service = PaymentVerificationService(registry, repository, orderService, systemEvents, publisher, Clock.systemUTC())

        // In-memory payment row with compare-and-set semantics of the real repository.
        var stored: Payment = payment()

        beforeTest {
            clearAllMocks()
            stored = payment()
            every { registry.requireRegistered(PaymentProvider.COMGATE) } returns gateway
            every { orderService.requireByOrderId(ORDER_ID) } returns order()
            every { repository.findByProviderReference(PaymentProvider.COMGATE, TRANS_ID) } answers { stored }
            every { repository.requireById(any()) } answers { stored }
            every { repository.recordStatusCheck(any(), any(), any(), any()) } returns true
            every { repository.compareAndSetStatus(any(), any(), any(), any(), any(), any(), any()) } answers {
                val newStatus = secondArg<PaymentStatus>()
                val method = arg<PaymentMethod?>(5)
                if (stored.status in newStatus.allowedPredecessors()) {
                    stored = stored.copy(status = newStatus, method = method ?: stored.method)
                    true
                } else {
                    false
                }
            }
        }

        val notification = IncomingNotification("application/json", "{}".toByteArray(), "89.185.236.55")

        test("verified PAID marks payment and order paid once and publishes the invoicing event") {
            every { gateway.parseNotification(notification) } returns NotificationReference(TRANS_ID)
            every { gateway.getPaymentStatus(TRANS_ID) } returns state(PaymentStatus.PAID)
            every { orderService.confirmPayment(ORDER_ID, PaymentMethod.ONLINE_BANK) } returns PaymentConfirmationResult.CONFIRMED

            val result = service.handleNotification(PaymentProvider.COMGATE, notification)!!

            result.outcome shouldBe VerificationOutcome.APPLIED
            result.payment.status shouldBe PaymentStatus.PAID
            result.payment.method shouldBe PaymentMethod.ONLINE_BANK
            verify(exactly = 1) { orderService.confirmPayment(ORDER_ID, PaymentMethod.ONLINE_BANK) }
            verify(exactly = 1) { publisher.publishEvent(any<GatewayPaymentConfirmedEvent>()) }
        }

        test("repeated PAID notification does not confirm the order again") {
            stored = payment(PaymentStatus.PAID)
            every { gateway.parseNotification(notification) } returns NotificationReference(TRANS_ID)
            every { gateway.getPaymentStatus(TRANS_ID) } returns state(PaymentStatus.PAID)
            every { orderService.confirmPayment(ORDER_ID, any()) } returns PaymentConfirmationResult.ALREADY_PAID
            every { orderService.requireByOrderId(ORDER_ID) } returns order(OrderState.PAID)

            val result = service.handleNotification(PaymentProvider.COMGATE, notification)!!

            result.outcome shouldBe VerificationOutcome.APPLIED
            verify(exactly = 0) { publisher.publishEvent(any<Any>()) }
            verify(exactly = 0) { systemEvents.logWarn(any(), SystemEventType.PAYMENT_DUPLICATE, any(), any(), any(), any(), any(), any()) }
            verify { repository.recordStatusCheck("payment-1", "PAID", null, any()) }
        }

        test("PAID payment of an order paid before by another method is a duplicate") {
            every { gateway.getPaymentStatus(TRANS_ID) } returns state(PaymentStatus.PAID)
            every { orderService.requireByOrderId(ORDER_ID) } returns order(OrderState.PAID)
            every { orderService.confirmPayment(ORDER_ID, any()) } returns PaymentConfirmationResult.ALREADY_PAID

            service.verifyAndApply(stored).outcome shouldBe VerificationOutcome.DUPLICATE
            verify { systemEvents.logWarn(any(), SystemEventType.PAYMENT_DUPLICATE, any(), any(), any(), any(), any(), any()) }
        }

        test("PAID payment of a refunded order is recorded but the order is not paid") {
            every { gateway.getPaymentStatus(TRANS_ID) } returns state(PaymentStatus.PAID)
            every { orderService.requireByOrderId(ORDER_ID) } returns order(OrderState.REFUNDED)
            every { orderService.confirmPayment(ORDER_ID, any()) } returns PaymentConfirmationResult.NOT_PAYABLE

            service.verifyAndApply(stored).outcome shouldBe VerificationOutcome.ORDER_NOT_PAYABLE
            stored.status shouldBe PaymentStatus.PAID
        }

        test("CANCELLED is applied without order change") {
            every { gateway.getPaymentStatus(TRANS_ID) } returns state(PaymentStatus.CANCELLED)

            service.verifyAndApply(stored).payment.status shouldBe PaymentStatus.CANCELLED
            verify(exactly = 0) { orderService.confirmPayment(any(), any()) }
        }

        test("PENDING and AUTHORIZED do not confirm the order") {
            every { gateway.getPaymentStatus(TRANS_ID) } returns state(PaymentStatus.PENDING)
            service.verifyAndApply(stored).payment.status shouldBe PaymentStatus.PENDING

            every { gateway.getPaymentStatus(TRANS_ID) } returns state(PaymentStatus.AUTHORIZED)
            service.verifyAndApply(stored).payment.status shouldBe PaymentStatus.AUTHORIZED
            verify(exactly = 0) { orderService.confirmPayment(any(), any()) }
        }

        test("late PENDING after PAID does not change the payment") {
            stored = payment(PaymentStatus.PAID)
            every { gateway.getPaymentStatus(TRANS_ID) } returns state(PaymentStatus.CANCELLED)
            service.verifyAndApply(stored).payment.status shouldBe PaymentStatus.PAID
        }

        test("mismatching amount, order number or test flag changes nothing") {
            listOf(
                state(PaymentStatus.PAID).copy(amount = MinorUnitAmount(100, "CZK")),
                state(PaymentStatus.PAID).copy(amount = MinorUnitAmount(19900, "EUR")),
                state(PaymentStatus.PAID).copy(orderNumber = "999"),
                state(PaymentStatus.PAID).copy(test = false)
            ).forEach { mismatching ->
                every { gateway.getPaymentStatus(TRANS_ID) } returns mismatching
                service.verifyAndApply(stored).outcome shouldBe VerificationOutcome.MISMATCH
            }
            stored.status shouldBe PaymentStatus.PENDING
            verify(exactly = 0) { orderService.confirmPayment(any(), any()) }
            verify(exactly = 4) {
                systemEvents.logWarn(any(), SystemEventType.PAYMENT_VERIFICATION_MISMATCH, any(), any(), any(), any(), any(), any())
            }
        }

        test("unknown transaction returns null without status call") {
            every { gateway.parseNotification(notification) } returns NotificationReference("XXXX-XXXX-XXXX")
            every { repository.findByProviderReference(PaymentProvider.COMGATE, "XXXX-XXXX-XXXX") } returns null

            service.handleNotification(PaymentProvider.COMGATE, notification) shouldBe null
            verify(exactly = 0) { gateway.getPaymentStatus(any()) }
        }

        test("invalid credentials are rejected and logged") {
            every { gateway.parseNotification(notification) } throws
                PaymentGatewayAuthenticationException(PaymentProvider.COMGATE, "invalid")

            shouldThrow<PaymentGatewayAuthenticationException> { service.handleNotification(PaymentProvider.COMGATE, notification) }
            verify(exactly = 0) { gateway.getPaymentStatus(any()) }
            verify { systemEvents.logWarn(any(), SystemEventType.PAYMENT_NOTIFICATION_REJECTED, any(), any(), any(), any(), any(), any()) }
        }

        test("status API timeout propagates so the provider repeats the notification") {
            every { gateway.parseNotification(notification) } returns NotificationReference(TRANS_ID)
            every { gateway.getPaymentStatus(TRANS_ID) } throws PaymentGatewayTimeoutException(PaymentProvider.COMGATE, "timeout")

            shouldThrow<PaymentGatewayTimeoutException> { service.handleNotification(PaymentProvider.COMGATE, notification) }
            stored.status shouldBe PaymentStatus.PENDING
        }
    })
