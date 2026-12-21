package org.xbery.artbeams.orders.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.error.NotFoundException
import org.xbery.artbeams.emailworkflows.service.EmailWorkflowTriggerService
import org.xbery.artbeams.mailing.api.MailingApi
import org.xbery.artbeams.members.service.MemberSectionMailer
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.OrderItem
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.domain.PaymentConfirmationResult
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.orders.repository.OrderItemRepository
import org.xbery.artbeams.orders.repository.OrderRepository
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.systemevents.service.SystemEventLogService
import org.xbery.artbeams.users.domain.CommonRoles
import org.xbery.artbeams.users.domain.Role
import org.xbery.artbeams.users.domain.User
import org.xbery.artbeams.users.password.setup.service.PasswordSetupMailer
import org.xbery.artbeams.users.repository.UserRepository
import java.math.BigDecimal
import java.time.Instant

class OrderServiceImplPaymentTest :
    StringSpec({
        val now = Instant.parse("2026-12-01T10:00:00Z")

        fun attrs(id: String) = AssetAttributes(id, now, "user-1", now, "user-1")

        val confirmation = PaymentMethod.SIMPLESHOP
        val item = OrderItem(attrs("item-1"), "order-1", "product-1", 1, Price(BigDecimal("490"), "CZK"), null)
        val confirmedOrder = Order(attrs("order-1"), "2512010001", OrderState.CONFIRMED, emptyList())
        val user = User(attrs("user-1"), "jana@example.com", "", "Jana", "Nova", "jana@example.com", emptyList())

        class Fixture {
            val orderRepository = mockk<OrderRepository>()
            val orderItemRepository = mockk<OrderItemRepository>()
            val userRepository = mockk<UserRepository>()
            val passwordSetupMailer = mockk<PasswordSetupMailer>(relaxed = true)
            val memberSectionMailer = mockk<MemberSectionMailer>(relaxed = true)
            val productService = mockk<ProductService>()
            val emailWorkflowTriggerService = mockk<EmailWorkflowTriggerService>(relaxed = true)
            val systemEventLogService = mockk<SystemEventLogService>(relaxed = true)
            val mailingApi = mockk<MailingApi>(relaxed = true)
            val service = OrderServiceImpl(
                orderRepository,
                orderItemRepository,
                mockk(relaxed = true),
                userRepository,
                passwordSetupMailer,
                memberSectionMailer,
                productService,
                mailingApi,
                mockk(relaxed = true),
                mockk(relaxed = true),
                systemEventLogService,
                emailWorkflowTriggerService
            )

            init {
                every { userRepository.findByIdWithRoles("user-1") } returns user
                every { orderItemRepository.findByOrderId("order-1") } returns listOf(item)
                every { productService.findProducts() } returns emptyList()
            }
        }

        "first payment confirmation marks order paid and sends access e-mail once" {
            val f = Fixture()
            every { f.orderRepository.markPaidWhenPayable("order-1", confirmation) } returns true
            every { f.orderRepository.requireById("order-1") } returns confirmedOrder.copy(state = OrderState.PAID)

            f.service.confirmPayment("order-1", confirmation) shouldBe PaymentConfirmationResult.CONFIRMED

            verify(exactly = 1) { f.passwordSetupMailer.sendPasswordSetupMail("jana@example.com") }
            verify(exactly = 1) { f.emailWorkflowTriggerService.startForAcquisition("user-1", "product-1", "item-1", true) }
        }

        "repeated payment confirmation changes nothing and sends no e-mail" {
            val f = Fixture()
            every { f.orderRepository.markPaidWhenPayable("order-1", confirmation) } returns false
            every { f.orderRepository.requireById("order-1") } returns confirmedOrder.copy(state = OrderState.PAID)

            f.service.confirmPayment("order-1", confirmation) shouldBe PaymentConfirmationResult.ALREADY_PAID

            verify(exactly = 0) { f.passwordSetupMailer.sendPasswordSetupMail(any()) }
            verify(exactly = 0) { f.memberSectionMailer.sendMemberSectionLoginMail(any()) }
            verify(exactly = 0) { f.emailWorkflowTriggerService.startForAcquisition(any(), any(), any(), any()) }
        }

        "payment confirmation of refunded order is not applied" {
            val f = Fixture()
            every { f.orderRepository.markPaidWhenPayable("order-1", confirmation) } returns false
            every { f.orderRepository.requireById("order-1") } returns confirmedOrder.copy(state = OrderState.REFUNDED)

            f.service.confirmPayment("order-1", confirmation) shouldBe PaymentConfirmationResult.NOT_PAYABLE

            verify(exactly = 0) { f.passwordSetupMailer.sendPasswordSetupMail(any()) }
        }

        "payment confirmation of unknown order fails with not found" {
            val f = Fixture()
            every { f.orderRepository.markPaidWhenPayable("missing", confirmation) } returns false
            every { f.orderRepository.requireById("missing") } throws NotFoundException("Order missing not found")

            shouldThrow<NotFoundException> { f.service.confirmPayment("missing", confirmation) }
        }

        "failed post-payment processing is recorded as system event" {
            val f = Fixture()
            every { f.orderRepository.markPaidWhenPayable("order-1", confirmation) } returns true
            every { f.orderRepository.requireById("order-1") } returns confirmedOrder.copy(state = OrderState.PAID)
            every { f.passwordSetupMailer.sendPasswordSetupMail(any()) } throws IllegalStateException("mail down")

            f.service.confirmPayment("order-1", confirmation) shouldBe PaymentConfirmationResult.CONFIRMED_WITH_PROCESSING_ERROR

            verify(exactly = 1) { f.systemEventLogService.logError(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
        }

        "admin change to PAID confirms unpaid order with manual payment method" {
            val f = Fixture()
            val adminConfirmation = PaymentMethod.ADMIN_MANUAL
            every { f.orderRepository.markPaidWhenPayable("order-1", adminConfirmation) } returns true
            every { f.orderRepository.requireById("order-1") } returns confirmedOrder.copy(state = OrderState.PAID)

            f.service.updateOrderState("order-1", OrderState.PAID) shouldBe true

            verify(exactly = 1) { f.passwordSetupMailer.sendPasswordSetupMail("jana@example.com") }
            verify(exactly = 0) { f.orderRepository.updateOrderState(any(), any()) }
        }

        "admin change of shipped order back to PAID only changes state without e-mails" {
            val f = Fixture()
            every { f.orderRepository.markPaidWhenPayable("order-1", any()) } returns false
            every { f.orderRepository.requireById("order-1") } returns confirmedOrder.copy(state = OrderState.SHIPPED)
            every { f.orderRepository.updateOrderState("order-1", OrderState.PAID) } returns true

            f.service.updateOrderState("order-1", OrderState.PAID) shouldBe true

            verify(exactly = 0) { f.passwordSetupMailer.sendPasswordSetupMail(any()) }
            verify(exactly = 1) { f.orderRepository.updateOrderState("order-1", OrderState.PAID) }
        }

        "payment of an existing member with password sends member section access e-mail instead of password setup" {
            val f = Fixture()
            val member = user.copy(password = "hash", roles = listOf(Role(attrs("role-1"), CommonRoles.MEMBER.roleName)))
            every { f.userRepository.findByIdWithRoles("user-1") } returns member
            every { f.orderRepository.markPaidWhenPayable("order-1", confirmation) } returns true
            every { f.orderRepository.requireById("order-1") } returns confirmedOrder.copy(state = OrderState.PAID)

            f.service.confirmPayment("order-1", confirmation) shouldBe PaymentConfirmationResult.CONFIRMED

            verify(exactly = 1) { f.memberSectionMailer.sendMemberSectionLoginMail("jana@example.com") }
            verify(exactly = 0) { f.passwordSetupMailer.sendPasswordSetupMail(any()) }
        }

        "payment of a member without password sends password setup e-mail" {
            val f = Fixture()
            val member = user.copy(roles = listOf(Role(attrs("role-1"), CommonRoles.MEMBER.roleName)))
            every { f.userRepository.findByIdWithRoles("user-1") } returns member
            every { f.orderRepository.markPaidWhenPayable("order-1", confirmation) } returns true
            every { f.orderRepository.requireById("order-1") } returns confirmedOrder.copy(state = OrderState.PAID)

            f.service.confirmPayment("order-1", confirmation)

            verify(exactly = 1) { f.passwordSetupMailer.sendPasswordSetupMail("jana@example.com") }
            verify(exactly = 0) { f.memberSectionMailer.sendMemberSectionLoginMail(any()) }
        }

        "payment subscribes the customer to the mailing group of the product" {
            val f = Fixture()
            val product = mockk<Product> {
                every { id } returns "product-1"
                every { title } returns "Kniha"
                every { mailingGroupId } returns "group-1"
            }
            every { f.productService.findProducts() } returns listOf(product)
            every { f.orderRepository.markPaidWhenPayable("order-1", confirmation) } returns true
            every { f.orderRepository.requireById("order-1") } returns confirmedOrder.copy(state = OrderState.PAID)

            f.service.confirmPayment("order-1", confirmation)

            verify(exactly = 1) { f.mailingApi.subscribeToGroup("jana@example.com", "Jana Nova", "group-1", null) }
        }

        "mailing group failure does not stop the access e-mail" {
            val f = Fixture()
            val product = mockk<Product> {
                every { id } returns "product-1"
                every { title } returns "Kniha"
                every { mailingGroupId } returns "group-1"
            }
            every { f.productService.findProducts() } returns listOf(product)
            every { f.mailingApi.subscribeToGroup(any(), any(), any(), any()) } throws IllegalStateException("MailerLite down")
            every { f.orderRepository.markPaidWhenPayable("order-1", confirmation) } returns true
            every { f.orderRepository.requireById("order-1") } returns confirmedOrder.copy(state = OrderState.PAID)

            f.service.confirmPayment("order-1", confirmation) shouldBe PaymentConfirmationResult.CONFIRMED

            verify(exactly = 1) { f.passwordSetupMailer.sendPasswordSetupMail("jana@example.com") }
        }

        "payment confirmation of refunded order sends no e-mail and starts no e-mail series" {
            val f = Fixture()
            every { f.orderRepository.markPaidWhenPayable("order-1", confirmation) } returns false
            every { f.orderRepository.requireById("order-1") } returns confirmedOrder.copy(state = OrderState.REFUNDED)

            f.service.confirmPayment("order-1", confirmation) shouldBe PaymentConfirmationResult.NOT_PAYABLE

            verify(exactly = 0) { f.memberSectionMailer.sendMemberSectionLoginMail(any()) }
            verify(exactly = 0) { f.mailingApi.subscribeToGroup(any(), any(), any(), any()) }
            verify(exactly = 0) { f.emailWorkflowTriggerService.startForAcquisition(any(), any(), any(), any()) }
        }
    })
