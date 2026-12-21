package org.xbery.artbeams.payments.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.xbery.artbeams.config.repository.TestAppConfig
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.payments.domain.PaymentProvider
import org.xbery.artbeams.payments.domain.PaymentStatus
import org.xbery.artbeams.payments.gateway.CheckoutOption
import org.xbery.artbeams.payments.gateway.PaymentGatewayRegistry
import org.xbery.artbeams.payments.service.PaymentTestFixtures.ORDER_NUMBER
import org.xbery.artbeams.payments.service.PaymentTestFixtures.order
import org.xbery.artbeams.payments.service.PaymentTestFixtures.payment
import org.xbery.artbeams.payments.service.PaymentTestFixtures.product
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.userproducts.service.UserProductService
import org.xbery.artbeams.users.domain.User
import org.xbery.artbeams.users.repository.UserRepository
import org.xbery.artbeams.users.service.UserSubscriptionService

class CheckoutServiceTest :
    FunSpec({
        val registry = mockk<PaymentGatewayRegistry>()
        val paymentService = mockk<PaymentService>()
        val orderService = mockk<OrderService>()
        val userSubscriptionService = mockk<UserSubscriptionService>()
        val userProductService = mockk<UserProductService>(relaxed = true)
        val userRepository = mockk<UserRepository>()
        val service = CheckoutService(
            registry,
            paymentService,
            orderService,
            userSubscriptionService,
            userProductService,
            userRepository,
            TestAppConfig(mapOf(CheckoutService.WEB_BASE_URL_KEY to "https://www.vysnenezdravi.cz/"))
        )
        val user = mockk<User>()
        val valid = CheckoutInput(" jan@example.com ", " Jan Novák ", PaymentMethod.ONLINE_CARD, termsAccepted = true)

        beforeTest {
            clearAllMocks()
            every { user.id } returns "user-1"
            every { user.login } returns "jan@example.com"
            every { user.fullName } returns "Jan Novák"
            every { registry.anyGatewayEnabled() } returns true
            every { registry.checkoutOptions() } returns listOf(
                CheckoutOption(PaymentMethod.ONLINE_CARD, PaymentProvider.COMGATE),
                CheckoutOption(PaymentMethod.SIMPLESHOP, null)
            )
            every { registry.findOnlineOption(PaymentMethod.ONLINE_CARD) } returns
                CheckoutOption(PaymentMethod.ONLINE_CARD, PaymentProvider.COMGATE)
            every { registry.findOnlineOption(neq(PaymentMethod.ONLINE_CARD)) } returns null
        }

        test("valid input has no errors") {
            service.validate(valid) shouldBe emptyList()
        }

        test("invalid input reports all errors") {
            service.validate(CheckoutInput("not-an-email", "J", null, termsAccepted = false)) shouldContainExactlyInAnyOrder listOf(
                CheckoutService.ERROR_EMAIL,
                CheckoutService.ERROR_NAME,
                CheckoutService.ERROR_TERMS,
                CheckoutService.ERROR_METHOD
            )
            service.validate(valid.copy(method = PaymentMethod.SIMPLESHOP)) shouldBe listOf(CheckoutService.ERROR_METHOD)
            service.validate(valid.copy(fullName = "x".repeat(101))) shouldBe listOf(CheckoutService.ERROR_NAME)
        }

        test("checkout creates unpaid order and starts payment with server-side data") {
            every { orderService.generateOrderNumber() } returns ORDER_NUMBER
            every {
                userSubscriptionService.createOrUpdateUserWithOrderAndConsent(
                    "Jan Novák",
                    "jan@example.com",
                    product,
                    ORDER_NUMBER,
                    OrderState.CREATED,
                    PaymentMethod.ONLINE_CARD
                )
            } returns user
            every { orderService.requireByOrderNumber(ORDER_NUMBER) } returns order()
            every { paymentService.startPayment(order(), product, PaymentMethod.ONLINE_CARD, any(), any()) } returns payment()

            val result = service.startCheckout(product, valid)

            result.payment.status shouldBe PaymentStatus.PENDING
            verify { userProductService.addProductToUserLibrary("user-1", product.id) }
            verify {
                paymentService.startPayment(
                    order(),
                    product,
                    PaymentMethod.ONLINE_CARD,
                    PaymentCustomer("jan@example.com", "Jan Novák"),
                    match { it.paid == "https://www.vysnenezdravi.cz/platba/vysledek?id=\${id}&refId=\${refId}" }
                )
            }
        }

        test("invalid input or free product never creates an order") {
            shouldThrow<IllegalArgumentException> { service.startCheckout(product, valid.copy(termsAccepted = false)) }
            val free = product.copy(priceRegular = Price.ZERO)
            shouldThrow<IllegalArgumentException> { service.startCheckout(free, valid) }
            verify(exactly = 0) { orderService.generateOrderNumber() }
        }

        test("free product or disabled gateways offer no checkout options") {
            service.checkoutOptions(product.copy(priceRegular = Price.ZERO)) shouldBe emptyList()
            every { registry.anyGatewayEnabled() } returns false
            service.checkoutOptions(product) shouldBe emptyList()
        }

        test("retry uses order owner data and rejects a paid order") {
            every { userRepository.findById("user-1") } returns user
            every { paymentService.startPayment(any(), product, PaymentMethod.ONLINE_CARD, any(), any()) } returns payment()

            service.retryPayment(order(), product, PaymentMethod.ONLINE_CARD)

            verify {
                paymentService.startPayment(
                    order(),
                    product,
                    PaymentMethod.ONLINE_CARD,
                    PaymentCustomer("jan@example.com", "Jan Novák"),
                    any()
                )
            }
            shouldThrow<IllegalArgumentException> { service.retryPayment(order(OrderState.PAID), product, PaymentMethod.ONLINE_CARD) }
        }
    })
