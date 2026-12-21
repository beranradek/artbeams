package org.xbery.artbeams.payments.admin

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.payments.comgate.api.ComgateApiException
import org.xbery.artbeams.payments.domain.PaymentStatus
import org.xbery.artbeams.payments.domain.VerificationOutcome
import org.xbery.artbeams.payments.domain.VerificationResult
import org.xbery.artbeams.payments.service.PaymentService
import org.xbery.artbeams.payments.service.PaymentTestFixtures.ORDER_ID
import org.xbery.artbeams.payments.service.PaymentTestFixtures.payment
import org.xbery.artbeams.payments.service.PaymentVerificationService
import org.xbery.artbeams.users.domain.User
import java.net.URLDecoder

class PaymentAdminControllerTest :
    FunSpec({
        val paymentService = mockk<PaymentService>()
        val verificationService = mockk<PaymentVerificationService>()
        val components = mockk<ControllerComponents>(relaxed = true)
        val controller = PaymentAdminController(paymentService, verificationService, components)
        val admin = mockk<User>()

        beforeTest {
            clearAllMocks()
            every { admin.id } returns "admin-1"
            every { components.getLoggedUser(any()) } returns admin
            every { paymentService.requirePayment("payment-1") } returns payment(PaymentStatus.PAID)
        }

        fun decoded(result: Any): String = URLDecoder.decode(result as String, Charsets.UTF_8)

        test("refund calls the service with the admin and reports success") {
            every { paymentService.refund("payment-1", "admin-1") } returns payment(PaymentStatus.REFUNDED)

            val result = decoded(controller.refund(ORDER_ID, "payment-1", MockHttpServletRequest()))

            result shouldStartWith "redirect:/admin/orders/$ORDER_ID?paymentMessage="
            result shouldContain "was refunded"
            verify { paymentService.refund("payment-1", "admin-1") }
        }

        test("rejected refund shows the documented Comgate error") {
            every { paymentService.refund(any(), any()) } throws ComgateApiException(1402, 200, "x", false)

            decoded(controller.refund(ORDER_ID, "payment-1", MockHttpServletRequest())) shouldContain
                "Comgate code 1402 - refund amount higher than allowed"
        }

        test("payment of another order is not found") {
            (controller.refund("other-order", "payment-1", MockHttpServletRequest()) as ModelAndView).viewName shouldBe "error404"
            (controller.checkStatus("other-order", "payment-1", MockHttpServletRequest()) as ModelAndView).viewName shouldBe "error404"
            verify(exactly = 0) { paymentService.refund(any(), any()) }
        }

        test("status check applies the verified state") {
            every { verificationService.verifyAndApply(any()) } returns
                VerificationResult(payment(PaymentStatus.PAID), VerificationOutcome.APPLIED)

            decoded(controller.checkStatus(ORDER_ID, "payment-1", MockHttpServletRequest())) shouldContain "PAID (APPLIED)"
        }
    })
