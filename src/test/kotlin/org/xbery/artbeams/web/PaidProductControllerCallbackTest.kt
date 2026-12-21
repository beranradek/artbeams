package org.xbery.artbeams.web

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.http.HttpStatus
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.error.ForbiddenException
import org.xbery.artbeams.common.error.NotFoundException
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.OrderItem
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.domain.PaymentConfirmationResult
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.simpleshop.config.SimpleShopConfig
import org.xbery.artbeams.simpleshop.service.SimpleShopApiClient
import org.xbery.artbeams.simpleshop.service.SimpleShopCallbackVerifier
import org.xbery.artbeams.simpleshop.service.SimpleShopPaymentMethodResolver
import org.xbery.artbeams.userproducts.service.UserProductService
import org.xbery.artbeams.users.domain.User
import org.xbery.artbeams.users.service.UserService
import org.xbery.artbeams.users.service.UserSubscriptionService
import java.math.BigDecimal
import java.time.Instant
import jakarta.servlet.http.HttpServletRequest

class PaidProductControllerCallbackTest :
    StringSpec({
        val secret = "s3cr3t-webhook-value-0123456789abcdef"
        val now = Instant.parse("2026-12-01T10:00:00Z")

        fun attrs(id: String, createdBy: String = "admin") = AssetAttributes(id, now, createdBy, now, createdBy)

        val product = Product(
            attrs("product-1"),
            "kniha",
            "Kniha",
            null,
            null,
            null,
            null,
            null,
            null,
            Price(BigDecimal("490"), "CZK"),
            null,
            null
        )
        val user = User(attrs("user-1"), "jana@example.com", "", "Jana", "Nova", "jana@example.com", emptyList())
        val order = Order(
            common = attrs("order-1", "user-1"),
            orderNumber = "2512010001",
            state = OrderState.CONFIRMED,
            items = listOf(
                OrderItem(attrs("item-1", "user-1"), "order-1", "product-1", 1, Price(BigDecimal("490"), "CZK"), null)
            )
        )

        class Fixture {
            val productService = mockk<ProductService>()
            val userService = mockk<UserService>()
            val orderService = mockk<OrderService>()
            val userSubscriptionService = mockk<UserSubscriptionService>()
            val userProductService = mockk<UserProductService>(relaxed = true)
            val simpleShopApiClient = mockk<SimpleShopApiClient>()
            val simpleShopConfig = mockk<SimpleShopConfig>()
            val callbackVerifier = mockk<SimpleShopCallbackVerifier>(relaxed = true)
            val request = mockk<HttpServletRequest>(relaxed = true)
            val controller = PaidProductController(
                mockk(relaxed = true),
                mockk(relaxed = true),
                productService,
                userSubscriptionService,
                userService,
                orderService,
                userProductService,
                simpleShopApiClient,
                SimpleShopPaymentMethodResolver(simpleShopConfig),
                callbackVerifier,
                mockk(relaxed = true)
            )

            init {
                every { productService.requireBySlug("kniha") } returns product
                every { productService.requireBySlug("unknown") } throws NotFoundException("Product unknown not found")
                every { userService.requireByLogin("jana@example.com") } returns user
                every { orderService.requireByOrderNumber("2512010001") } returns order
                every { orderService.requireByOrderNumber("9999999999") } throws NotFoundException("Order not found")
                every { simpleShopConfig.getBankTransferPaymentMethodIds() } returns setOf("7")
                every { simpleShopConfig.getGatewayPaymentMethodIds() } returns setOf("9")
                every { callbackVerifier.verifyWebhookSecret(any()) } answers {
                    if (firstArg<String?>() != secret) throw ForbiddenException("Invalid secret")
                }
            }
        }

        "paid callback confirms payment of the order" {
            val f = Fixture()
            every { f.orderService.confirmPayment("order-1", any()) } returns PaymentConfirmationResult.CONFIRMED

            val response = f.controller.updateOrderPaid(f.request, "kniha", "jana@example.com", "2512010001", secret, "123", null)

            response.statusCode shouldBe HttpStatus.OK
            verify(exactly = 1) {
                f.orderService.confirmPayment("order-1", PaymentMethod.SIMPLESHOP)
            }
            verify { f.callbackVerifier.verifyPaymentViaApiIfEnabled("123", "2512010001") }
        }

        "paid callback with configured bank transfer payment method id records bank transfer" {
            val f = Fixture()
            every { f.orderService.confirmPayment("order-1", any()) } returns PaymentConfirmationResult.CONFIRMED

            val response = f.controller.updateOrderPaid(f.request, "kniha", "Jana@Example.com ", "2512010001", secret, null, "7")

            response.statusCode shouldBe HttpStatus.OK
            verify { f.orderService.confirmPayment("order-1", PaymentMethod.BANK_TRANSFER) }
        }

        "repeated paid callback returns OK and reports already paid order" {
            val f = Fixture()
            every { f.orderService.confirmPayment("order-1", any()) } returns PaymentConfirmationResult.ALREADY_PAID

            val response = f.controller.updateOrderPaid(f.request, "kniha", "jana@example.com", "2512010001", secret, null, null)

            response.statusCode shouldBe HttpStatus.OK
            response.body shouldBe "Order was already paid"
        }

        "paid callback for refunded order returns conflict" {
            val f = Fixture()
            every { f.orderService.confirmPayment("order-1", any()) } returns PaymentConfirmationResult.NOT_PAYABLE

            val response = f.controller.updateOrderPaid(f.request, "kniha", "jana@example.com", "2512010001", secret, null, null)

            response.statusCode shouldBe HttpStatus.CONFLICT
        }

        "paid callback with bad secret is forbidden and changes nothing" {
            val f = Fixture()

            val response = f.controller.updateOrderPaid(f.request, "kniha", "jana@example.com", "2512010001", "wrong", null, null)

            response.statusCode shouldBe HttpStatus.FORBIDDEN
            response.body!!.contains("wrong") shouldBe false
            verify(exactly = 0) { f.orderService.confirmPayment(any(), any()) }
        }

        "paid callback with missing secret is forbidden" {
            val f = Fixture()

            val response = f.controller.updateOrderPaid(f.request, "kniha", "jana@example.com", "2512010001", null, null, null)

            response.statusCode shouldBe HttpStatus.FORBIDDEN
            verify(exactly = 0) { f.orderService.confirmPayment(any(), any()) }
        }

        "paid callback for unknown product returns not found" {
            val f = Fixture()

            val response = f.controller.updateOrderPaid(f.request, "unknown", "jana@example.com", "2512010001", secret, null, null)

            response.statusCode shouldBe HttpStatus.NOT_FOUND
            verify(exactly = 0) { f.orderService.confirmPayment(any(), any()) }
        }

        "paid callback for unknown order returns not found" {
            val f = Fixture()

            val response = f.controller.updateOrderPaid(f.request, "kniha", "jana@example.com", "9999999999", secret, null, null)

            response.statusCode shouldBe HttpStatus.NOT_FOUND
            verify(exactly = 0) { f.orderService.confirmPayment(any(), any()) }
        }

        "paid callback for order of another user returns not found" {
            val f = Fixture()
            val otherUser = user.copy(common = attrs("user-2"), login = "petr@example.com")
            every { f.userService.requireByLogin("petr@example.com") } returns otherUser

            val response = f.controller.updateOrderPaid(f.request, "kniha", "petr@example.com", "2512010001", secret, null, null)

            response.statusCode shouldBe HttpStatus.NOT_FOUND
            verify(exactly = 0) { f.orderService.confirmPayment(any(), any()) }
        }

        "paid callback with invalid input is rejected" {
            val f = Fixture()

            f.controller
                .updateOrderPaid(f.request, "kniha", "not-an-email", "2512010001", secret, null, null)
                .statusCode shouldBe HttpStatus.BAD_REQUEST
            f.controller
                .updateOrderPaid(f.request, "kniha", "jana@example.com", "1' OR '1'='1", secret, null, null)
                .statusCode shouldBe HttpStatus.BAD_REQUEST
            f.controller
                .updateOrderPaid(f.request, "kniha", "jana@example.com", "2512010001", secret, "12a", null)
                .statusCode shouldBe HttpStatus.BAD_REQUEST
            verify(exactly = 0) { f.orderService.confirmPayment(any(), any()) }
        }

        "paid callback rejected by SimpleShop API verification changes nothing" {
            val f = Fixture()
            every { f.callbackVerifier.verifyPaymentViaApiIfEnabled(any(), any()) } throws ForbiddenException("not paid")

            val response = f.controller.updateOrderPaid(f.request, "kniha", "jana@example.com", "2512010001", secret, "123", null)

            response.statusCode shouldBe HttpStatus.FORBIDDEN
            verify(exactly = 0) { f.orderService.confirmPayment(any(), any()) }
        }

        "ordered callback creates order paid through SimpleShop" {
            val f = Fixture()
            every { f.orderService.findByOrderNumber("2512010001") } returns null
            every {
                f.userSubscriptionService.createOrUpdateUserWithOrderAndConsent(any(), any(), any(), any(), any(), any())
            } returns user

            val response = f.controller.createOrder(f.request, "kniha", "jana@example.com", "2512010001", secret, null)

            response.statusCode shouldBe HttpStatus.OK
            verify(exactly = 1) {
                f.userSubscriptionService.createOrUpdateUserWithOrderAndConsent(
                    null,
                    "jana@example.com",
                    product,
                    "2512010001",
                    OrderState.CONFIRMED,
                    PaymentMethod.SIMPLESHOP
                )
            }
            verify { f.userProductService.addProductToUserLibrary("user-1", "product-1") }
        }

        "repeated ordered callback does not create the order again" {
            val f = Fixture()
            every { f.orderService.findByOrderNumber("2512010001") } returns order

            val response = f.controller.createOrder(f.request, "kniha", "jana@example.com", "2512010001", secret, null)

            response.statusCode shouldBe HttpStatus.OK
            response.body shouldBe "Order already exists"
            verify(exactly = 0) {
                f.userSubscriptionService.createOrUpdateUserWithOrderAndConsent(any(), any(), any(), any(), any(), any())
            }
        }

        "ordered callback with bad secret is forbidden and creates nothing" {
            val f = Fixture()

            val response = f.controller.createOrder(f.request, "kniha", "jana@example.com", "2512010001", "bad", null)

            response.statusCode shouldBe HttpStatus.FORBIDDEN
            verify(exactly = 0) {
                f.userSubscriptionService.createOrUpdateUserWithOrderAndConsent(any(), any(), any(), any(), any(), any())
            }
        }

        "ordered callback for unknown product returns not found" {
            val f = Fixture()

            val response = f.controller.createOrder(f.request, "unknown", "jana@example.com", "2512010001", secret, null)

            response.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        "delivery page with bad secret shows error page" {
            val f = Fixture()
            every { f.callbackVerifier.verifyDeliveryPageSecret(any()) } throws ForbiddenException("Invalid secret")

            val result = f.controller.showDeliveryInfo(f.request, "kniha", "jana@example.com", "2512010001", "bad")

            val mav = result as org.springframework.web.servlet.ModelAndView
            mav.viewName shouldBe "error"
            mav.status shouldBe HttpStatus.FORBIDDEN
        }

        "paid callback with configured gateway payment method id records gateway payment" {
            val f = Fixture()
            every { f.orderService.confirmPayment("order-1", any()) } returns PaymentConfirmationResult.CONFIRMED

            val response = f.controller.updateOrderPaid(f.request, "kniha", "jana@example.com", "2512010001", secret, "123", "9")

            response.statusCode shouldBe HttpStatus.OK
            verify(exactly = 1) { f.orderService.confirmPayment("order-1", PaymentMethod.PAYMENT_GATEWAY) }
        }

        "paid callback without payment method id keeps gateway payment method recorded at order time" {
            val f = Fixture()
            every { f.orderService.requireByOrderNumber("2512010001") } returns
                order.copy(paymentMethod = PaymentMethod.PAYMENT_GATEWAY)
            every { f.orderService.confirmPayment("order-1", any()) } returns PaymentConfirmationResult.CONFIRMED

            val response = f.controller.updateOrderPaid(f.request, "kniha", "jana@example.com", "2512010001", secret, "123", null)

            response.statusCode shouldBe HttpStatus.OK
            verify(exactly = 1) { f.orderService.confirmPayment("order-1", PaymentMethod.PAYMENT_GATEWAY) }
        }

        "ordered callback records payment method chosen in SimpleShop" {
            val f = Fixture()
            every { f.orderService.findByOrderNumber("2512010001") } returns null
            every {
                f.userSubscriptionService.createOrUpdateUserWithOrderAndConsent(any(), any(), any(), any(), any(), any())
            } returns user

            f.controller.createOrder(f.request, "kniha", "jana@example.com", "2512010001", secret, "9").statusCode shouldBe HttpStatus.OK
            f.controller.createOrder(f.request, "kniha", "jana@example.com", "2512010001", secret, " 7 ").statusCode shouldBe HttpStatus.OK

            verify(exactly = 1) {
                f.userSubscriptionService.createOrUpdateUserWithOrderAndConsent(
                    null,
                    "jana@example.com",
                    product,
                    "2512010001",
                    OrderState.CONFIRMED,
                    PaymentMethod.PAYMENT_GATEWAY
                )
            }
            verify(exactly = 1) {
                f.userSubscriptionService.createOrUpdateUserWithOrderAndConsent(
                    null,
                    "jana@example.com",
                    product,
                    "2512010001",
                    OrderState.CONFIRMED,
                    PaymentMethod.BANK_TRANSFER
                )
            }
        }
    })
