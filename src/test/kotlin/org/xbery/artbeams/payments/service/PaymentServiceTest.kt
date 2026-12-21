package org.xbery.artbeams.payments.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.xbery.artbeams.activitylog.service.UserActivityLogService
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.payments.comgate.api.ComgateApiException
import org.xbery.artbeams.payments.domain.MinorUnitAmount
import org.xbery.artbeams.payments.domain.Payment
import org.xbery.artbeams.payments.domain.PaymentProvider
import org.xbery.artbeams.payments.domain.PaymentStatus
import org.xbery.artbeams.payments.gateway.CheckoutOption
import org.xbery.artbeams.payments.gateway.CreatePaymentRequest
import org.xbery.artbeams.payments.gateway.CreatedPayment
import org.xbery.artbeams.payments.gateway.PaymentGateway
import org.xbery.artbeams.payments.gateway.PaymentGatewayRegistry
import org.xbery.artbeams.payments.gateway.RefundPaymentRequest
import org.xbery.artbeams.payments.gateway.ReturnUrls
import org.xbery.artbeams.payments.repository.PaymentRepository
import org.xbery.artbeams.payments.service.PaymentTestFixtures.ORDER_ID
import org.xbery.artbeams.payments.service.PaymentTestFixtures.TRANS_ID
import org.xbery.artbeams.payments.service.PaymentTestFixtures.order
import org.xbery.artbeams.payments.service.PaymentTestFixtures.payment
import org.xbery.artbeams.payments.service.PaymentTestFixtures.product
import org.xbery.artbeams.systemevents.domain.SystemEventType
import org.xbery.artbeams.systemevents.service.SystemEventLogService

class PaymentServiceTest :
    FunSpec({
        val gateway = mockk<PaymentGateway>()
        val registry = mockk<PaymentGatewayRegistry>()
        val repository = mockk<PaymentRepository>(relaxed = true)
        val orderService = mockk<OrderService>()
        val systemEvents = mockk<SystemEventLogService>(relaxed = true)
        val activityLog = mockk<UserActivityLogService>(relaxed = true)
        val service = PaymentService(registry, repository, orderService, systemEvents, activityLog)
        val returnUrls = ReturnUrls("https://x/paid", "https://x/cancelled", "https://x/pending")
        val customer = PaymentCustomer("jan@example.com", "Jan Novák")

        beforeTest {
            clearAllMocks()
            every { registry.findOnlineOption(PaymentMethod.ONLINE_CARD) } returns
                CheckoutOption(PaymentMethod.ONLINE_CARD, PaymentProvider.COMGATE)
            every { registry.findOnlineOption(PaymentMethod.SIMPLESHOP) } returns null
            every { registry.require(PaymentProvider.COMGATE) } returns gateway
            every { registry.requireRegistered(PaymentProvider.COMGATE) } returns gateway
            every { repository.create(any()) } answers { firstArg() }
        }

        test("starts payment with server-side amount and stores the provider reference") {
            val created = slot<Payment>()
            val request = slot<CreatePaymentRequest>()
            every { repository.create(capture(created)) } answers { firstArg() }
            every { gateway.createPayment(capture(request)) } returns
                CreatedPayment(TRANS_ID, "https://pay1.comgate.cz/init?id=$TRANS_ID", test = true)
            every { repository.requireById(any()) } answers { payment(PaymentStatus.PENDING) }

            val result = service.startPayment(order(), product, PaymentMethod.ONLINE_CARD, customer, returnUrls)

            result.status shouldBe PaymentStatus.PENDING
            created.captured.status shouldBe PaymentStatus.CREATED
            created.captured.amount shouldBe MinorUnitAmount(19900, "CZK")
            request.captured.amount shouldBe MinorUnitAmount(19900, "CZK")
            request.captured.orderNumber shouldBe PaymentTestFixtures.ORDER_NUMBER
            request.captured.customerFullName shouldBe "Jan Novák"
            verify {
                repository.markCreatedAtProvider(created.captured.id, TRANS_ID, "https://pay1.comgate.cz/init?id=$TRANS_ID", true, any())
            }
            verify { repository.updateOrderPaymentReference(ORDER_ID, PaymentProvider.COMGATE, TRANS_ID) }
        }

        test("gateway error marks the attempt FAILED and is reported") {
            every { gateway.createPayment(any()) } throws ComgateApiException(1309, 200, "incorrect amount", retryable = false)

            shouldThrow<ComgateApiException> {
                service.startPayment(order(), product, PaymentMethod.ONLINE_CARD, customer, returnUrls)
            }
            verify { repository.compareAndSetStatus(any(), PaymentStatus.FAILED, any(), errorReason = "1309") }
            verify { systemEvents.logError(any(), SystemEventType.PAYMENT_CREATE_FAILED, any(), any(), any(), any(), any(), any(), any()) }
            verify(exactly = 0) { repository.markCreatedAtProvider(any(), any(), any(), any(), any()) }
        }

        test("method that is not offered or a paid order are rejected before any provider call") {
            shouldThrow<IllegalArgumentException> {
                service.startPayment(order(), product, PaymentMethod.SIMPLESHOP, customer, returnUrls)
            }
            shouldThrow<IllegalArgumentException> {
                service.startPayment(order(OrderState.PAID), product, PaymentMethod.ONLINE_CARD, customer, returnUrls)
            }
            verify(exactly = 0) { gateway.createPayment(any()) }
        }

        test("refund of a paid payment refunds at the provider and marks payment and order refunded") {
            every { repository.requireById("payment-1") } returns payment(PaymentStatus.PAID)
            every { orderService.requireByOrderId(ORDER_ID) } returns order(OrderState.PAID)
            every { gateway.refund(any()) } returns Unit
            every { orderService.markOrderRefunded(ORDER_ID) } returns true

            service.refund("payment-1", "admin-1")

            verify {
                gateway.refund(RefundPaymentRequest(TRANS_ID, MinorUnitAmount(19900, "CZK"), PaymentTestFixtures.ORDER_NUMBER, true))
            }
            verify { repository.compareAndSetStatus("payment-1", PaymentStatus.REFUNDED, "admin-1") }
            verify { orderService.markOrderRefunded(ORDER_ID) }
        }

        test("rejected refund changes nothing") {
            every { repository.requireById("payment-1") } returns payment(PaymentStatus.PAID)
            every { orderService.requireByOrderId(ORDER_ID) } returns order(OrderState.PAID)
            every { gateway.refund(any()) } throws ComgateApiException(1402, 200, "refund amount higher than allowed", false)

            shouldThrow<ComgateApiException> { service.refund("payment-1", "admin-1") }
            verify(exactly = 0) { repository.compareAndSetStatus(any(), PaymentStatus.REFUNDED, any()) }
            verify(exactly = 0) { orderService.markOrderRefunded(any()) }
            verify { systemEvents.logError(any(), SystemEventType.PAYMENT_REFUND_FAILED, any(), any(), any(), any(), any(), any(), any()) }
        }

        test("only a paid payment can be refunded") {
            every { repository.requireById("payment-1") } returns payment(PaymentStatus.PENDING)
            shouldThrow<IllegalStateException> { service.refund("payment-1", "admin-1") }
            verify(exactly = 0) { gateway.refund(any()) }
        }

        test("cancel of pending payments tolerates provider rejection") {
            every { repository.findByOrderId(ORDER_ID) } returns
                listOf(payment(PaymentStatus.PENDING), payment(PaymentStatus.PAID).copy(providerReference = "ZZZZ-ZZZZ-ZZZZ"))
            every { gateway.cancelPayment(TRANS_ID) } throws ComgateApiException(1400, 200, "cannot cancel", false)

            service.cancelPendingPayments(ORDER_ID, "admin-1")

            verify(exactly = 1) { gateway.cancelPayment(any()) }
            verify(exactly = 0) { repository.compareAndSetStatus(any(), PaymentStatus.CANCELLED, any(), any()) }
        }
    })
