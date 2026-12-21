package org.xbery.artbeams.payments.controller

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap
import org.xbery.artbeams.common.antispam.recaptcha.domain.RecaptchaResult
import org.xbery.artbeams.common.antispam.recaptcha.service.RecaptchaService
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.payments.domain.PaymentProvider
import org.xbery.artbeams.payments.domain.PaymentStatus
import org.xbery.artbeams.payments.domain.VerificationOutcome
import org.xbery.artbeams.payments.domain.VerificationResult
import org.xbery.artbeams.payments.gateway.PaymentGatewayTimeoutException
import org.xbery.artbeams.payments.service.CheckoutResult
import org.xbery.artbeams.payments.service.CheckoutService
import org.xbery.artbeams.payments.service.PaymentService
import org.xbery.artbeams.payments.service.PaymentTestFixtures.ORDER_ID
import org.xbery.artbeams.payments.service.PaymentTestFixtures.ORDER_NUMBER
import org.xbery.artbeams.payments.service.PaymentTestFixtures.TRANS_ID
import org.xbery.artbeams.payments.service.PaymentTestFixtures.order
import org.xbery.artbeams.payments.service.PaymentTestFixtures.payment
import org.xbery.artbeams.payments.service.PaymentTestFixtures.product
import org.xbery.artbeams.payments.service.PaymentVerificationService
import org.xbery.artbeams.products.service.ProductService
import java.time.Clock

class PaymentCheckoutControllerTest :
    FunSpec({
        val productService = mockk<ProductService>()
        val orderService = mockk<OrderService>()
        val checkoutService = mockk<CheckoutService>()
        val paymentService = mockk<PaymentService>()
        val verificationService = mockk<PaymentVerificationService>()
        val recaptchaService = mockk<RecaptchaService>()
        val controller = PaymentCheckoutController(
            mockk(relaxed = true),
            productService,
            orderService,
            checkoutService,
            paymentService,
            verificationService,
            recaptchaService,
            Clock.systemUTC()
        )

        beforeTest {
            clearAllMocks()
            every { productService.findBySlug(product.slug) } returns product
            every { productService.findById(product.id) } returns product
            every { recaptchaService.verifyRecaptcha(any()) } returns RecaptchaResult(true, 0.9)
            every { checkoutService.validate(any()) } returns emptyList()
            every { checkoutService.checkoutOptions(any()) } returns emptyList()
        }

        fun checkout(
            request: MockHttpServletRequest = MockHttpServletRequest(),
            attributes: RedirectAttributesModelMap = RedirectAttributesModelMap()
        ) =
            controller.checkout(request, product.slug, "jan@example.com", "Jan Novák", "ONLINE_CARD", "1", attributes)

        test("valid checkout redirects to the hosted payment page and remembers the order in the session") {
            every { checkoutService.startCheckout(product, any()) } returns CheckoutResult(order(), payment())
            val request = MockHttpServletRequest()

            checkout(request) shouldBe "redirect:https://pay1.comgate.cz/init?id=$TRANS_ID"
            request.session!!.getAttribute("payments.checkoutOrders") shouldBe setOf(ORDER_NUMBER)
        }

        test("invalid input returns to the order page with errors and entered values") {
            every { checkoutService.validate(any()) } returns listOf(CheckoutService.ERROR_EMAIL)
            val attributes = RedirectAttributesModelMap()

            checkout(attributes = attributes) shouldBe "redirect:/produkt/${product.slug}/objednavka#platba"
            attributes.flashAttributes["checkoutErrors"] shouldBe listOf(CheckoutService.ERROR_EMAIL)
            attributes.flashAttributes["checkoutEmail"] shouldBe "jan@example.com"
            verify(exactly = 0) { checkoutService.startCheckout(any(), any()) }
            verify(exactly = 0) { recaptchaService.verifyRecaptcha(any()) }
        }

        test("failed reCAPTCHA creates no order") {
            every { recaptchaService.verifyRecaptcha(any()) } returns RecaptchaResult(false, 0.1)
            val attributes = RedirectAttributesModelMap()

            checkout(attributes = attributes)

            attributes.flashAttributes["checkoutErrors"] shouldBe listOf(CheckoutService.ERROR_CAPTCHA)
            verify(exactly = 0) { checkoutService.startCheckout(any(), any()) }
        }

        test("gateway failure returns to the order page with a payment error") {
            every { checkoutService.startCheckout(product, any()) } throws PaymentGatewayTimeoutException(PaymentProvider.COMGATE, "timeout")
            val attributes = RedirectAttributesModelMap()

            checkout(attributes = attributes) shouldBe "redirect:/produkt/${product.slug}/objednavka#platba"
            attributes.flashAttributes["checkoutErrors"] shouldBe listOf(CheckoutService.ERROR_PAYMENT)
        }

        test("result page verifies a pending payment server-side and ignores status in the URL") {
            val request = MockHttpServletRequest().apply { setParameter("status", "PAID") }
            every { paymentService.findByProviderReference(PaymentProvider.COMGATE, TRANS_ID) } returns payment()
            every { orderService.requireByOrderId(ORDER_ID) } returns order()
            every { verificationService.verifyAndApply(payment()) } returns
                VerificationResult(payment(PaymentStatus.CANCELLED), VerificationOutcome.APPLIED)

            val view = controller.showResult(request, TRANS_ID, ORDER_NUMBER)

            view.shouldBeInstanceOf<ModelAndView>()
            view.viewName shouldBe "payments/paymentResult"
            view.model["paymentStatus"] shouldBe "CANCELLED"
            view.model["orderPaid"] shouldBe false
            view.model["canRetry"] shouldBe false
        }

        test("result page offers retry only to the session that created the order") {
            val request = MockHttpServletRequest()
            request.getSession(true)!!.setAttribute("payments.checkoutOrders", setOf(ORDER_NUMBER))
            every { paymentService.findByProviderReference(PaymentProvider.COMGATE, TRANS_ID) } returns payment(PaymentStatus.CANCELLED)
            every { orderService.requireByOrderId(ORDER_ID) } returns order()

            val view = controller.showResult(request, TRANS_ID, null) as ModelAndView

            view.model["canRetry"] shouldBe true
            verify(exactly = 0) { verificationService.verifyAndApply(any()) }
        }

        test("paid order shows success without calling the provider") {
            every { paymentService.findByProviderReference(PaymentProvider.COMGATE, TRANS_ID) } returns payment(PaymentStatus.PAID)
            every { orderService.requireByOrderId(ORDER_ID) } returns order(OrderState.PAID)

            val view = controller.showResult(MockHttpServletRequest(), TRANS_ID, ORDER_NUMBER) as ModelAndView

            view.model["orderPaid"] shouldBe true
            verify(exactly = 0) { verificationService.verifyAndApply(any()) }
        }

        test("unknown or invalid transaction and wrong refId show not found") {
            every { paymentService.findByProviderReference(PaymentProvider.COMGATE, "XXXX-XXXX-XXXX") } returns null
            every { paymentService.findByProviderReference(PaymentProvider.COMGATE, TRANS_ID) } returns payment()
            every { orderService.requireByOrderId(ORDER_ID) } returns order()

            (controller.showResult(MockHttpServletRequest(), "XXXX-XXXX-XXXX", null) as ModelAndView).viewName shouldBe "error404"
            (controller.showResult(MockHttpServletRequest(), "../x", null) as ModelAndView).viewName shouldBe "error404"
            (controller.showResult(MockHttpServletRequest(), TRANS_ID, "999") as ModelAndView).viewName shouldBe "error404"
        }

        test("retry of an order from another session is not found") {
            every { orderService.findByOrderNumber(ORDER_NUMBER) } returns order()

            val view = controller.retry(MockHttpServletRequest(), ORDER_NUMBER, "ONLINE_CARD") as ModelAndView

            view.viewName shouldBe "error404"
            verify(exactly = 0) { checkoutService.retryPayment(any(), any(), any()) }
        }

        test("retry from the creating session redirects to a new payment") {
            val request = MockHttpServletRequest()
            request.getSession(true)!!.setAttribute("payments.checkoutOrders", setOf(ORDER_NUMBER))
            every { orderService.findByOrderNumber(ORDER_NUMBER) } returns order()
            every { checkoutService.retryPayment(order(), product, any()) } returns CheckoutResult(order(), payment())

            controller.retry(request, ORDER_NUMBER, "ONLINE_CARD") shouldBe "redirect:https://pay1.comgate.cz/init?id=$TRANS_ID"
        }

        test("unknown product of checkout is not found") {
            every { productService.findBySlug("x") } returns null
            (controller.checkout(MockHttpServletRequest(), "x", null, null, null, null, RedirectAttributesModelMap()) as ModelAndView)
                .viewName shouldBe "error404"
        }
    })
