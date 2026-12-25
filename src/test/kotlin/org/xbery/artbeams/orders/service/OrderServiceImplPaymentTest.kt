package org.xbery.artbeams.orders.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.service.UserActivityLogService
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.error.NotFoundException
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.domain.PaymentConfirmationResult
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.orders.repository.OrderRepository
import org.xbery.artbeams.postpayment.service.PostPaymentTaskService
import java.time.Instant

/** The steps that follow the payment are tested in the package postpayment. */
class OrderServiceImplPaymentTest :
    StringSpec({
        val now = Instant.parse("2026-12-01T10:00:00Z")
        val confirmation = PaymentMethod.SIMPLESHOP
        val confirmedOrder = Order(AssetAttributes("order-1", now, "user-1", now, "user-1"), "2512010001", OrderState.CONFIRMED, emptyList())

        class Fixture {
            val orderRepository = mockk<OrderRepository>()
            val postPaymentTaskService = mockk<PostPaymentTaskService>(relaxed = true)
            val activityLogService = mockk<UserActivityLogService>(relaxed = true)
            val service = OrderServiceImpl(
                orderRepository,
                mockk(),
                mockk(),
                activityLogService,
                mockk(),
                postPaymentTaskService,
                TransactionTemplate(mockk<PlatformTransactionManager>(relaxed = true))
            )

            fun orderIs(state: OrderState, payable: Boolean) {
                every { orderRepository.markPaidWhenPayable("order-1", any()) } returns payable
                every { orderRepository.requireById("order-1") } returns confirmedOrder.copy(state = state)
            }
        }

        "first payment confirmation marks order paid and schedules the following steps once" {
            val f = Fixture()
            f.orderIs(OrderState.PAID, payable = true)

            f.service.confirmPayment("order-1", confirmation) shouldBe PaymentConfirmationResult.CONFIRMED

            verify(exactly = 1) { f.postPaymentTaskService.scheduleForPaidOrder("order-1") }
            verify(exactly = 1) {
                f.activityLogService.logActivity("user-1", ActionType.PAYMENT_CONFIRMED, any(), "order-1", any(), any(), any())
            }
        }

        "repeated payment confirmation changes nothing and schedules nothing" {
            val f = Fixture()
            f.orderIs(OrderState.PAID, payable = false)

            f.service.confirmPayment("order-1", confirmation) shouldBe PaymentConfirmationResult.ALREADY_PAID

            verify(exactly = 0) { f.postPaymentTaskService.scheduleForPaidOrder(any()) }
        }

        "payment confirmation of refunded order is not applied and schedules nothing" {
            val f = Fixture()
            f.orderIs(OrderState.REFUNDED, payable = false)

            f.service.confirmPayment("order-1", confirmation) shouldBe PaymentConfirmationResult.NOT_PAYABLE

            verify(exactly = 0) { f.postPaymentTaskService.scheduleForPaidOrder(any()) }
        }

        "payment confirmation of unknown order fails with not found" {
            val f = Fixture()
            every { f.orderRepository.markPaidWhenPayable("missing", confirmation) } returns false
            every { f.orderRepository.requireById("missing") } throws NotFoundException("Order missing not found")

            shouldThrow<NotFoundException> { f.service.confirmPayment("missing", confirmation) }
        }

        "failure of the activity log does not affect the confirmed payment" {
            val f = Fixture()
            f.orderIs(OrderState.PAID, payable = true)
            every { f.activityLogService.logActivity(any(), any(), any(), any(), any(), any(), any()) } throws IllegalStateException("log down")

            f.service.confirmPayment("order-1", confirmation) shouldBe PaymentConfirmationResult.CONFIRMED
        }

        "admin change to PAID confirms unpaid order with manual payment method" {
            val f = Fixture()
            f.orderIs(OrderState.PAID, payable = true)

            f.service.updateOrderState("order-1", OrderState.PAID) shouldBe true

            verify(exactly = 1) { f.orderRepository.markPaidWhenPayable("order-1", PaymentMethod.ADMIN_MANUAL) }
            verify(exactly = 1) { f.postPaymentTaskService.scheduleForPaidOrder("order-1") }
            verify(exactly = 0) { f.orderRepository.updateOrderState(any(), any()) }
        }

        "admin change of shipped order back to PAID only changes state and schedules nothing" {
            val f = Fixture()
            f.orderIs(OrderState.SHIPPED, payable = false)
            every { f.orderRepository.updateOrderState("order-1", OrderState.PAID) } returns true

            f.service.updateOrderState("order-1", OrderState.PAID) shouldBe true

            verify(exactly = 0) { f.postPaymentTaskService.scheduleForPaidOrder(any()) }
            verify(exactly = 1) { f.orderRepository.updateOrderState("order-1", OrderState.PAID) }
        }
    })
