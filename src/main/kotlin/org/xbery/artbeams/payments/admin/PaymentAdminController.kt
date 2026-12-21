package org.xbery.artbeams.payments.admin

import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.payments.comgate.api.ComgateApiException
import org.xbery.artbeams.payments.gateway.PaymentGatewayException
import org.xbery.artbeams.payments.service.PaymentService
import org.xbery.artbeams.payments.service.PaymentVerificationService
import java.net.URLEncoder
import jakarta.servlet.http.HttpServletRequest

/**
 * Administration of gateway payments of an order: status check and full refund.
 * Access is restricted to administrators by the /admin path rules in SecurityConfig.
 *
 * @author Radek Beran
 */
@Controller
@RequestMapping("/admin/orders/{orderId}/payments/{paymentId}")
class PaymentAdminController(
    private val paymentService: PaymentService,
    private val verificationService: PaymentVerificationService,
    private val common: ControllerComponents
) : BaseController(common) {

    /** Verifies the payment status with the provider and applies it (same logic as for notifications). */
    @PostMapping("/check")
    fun checkStatus(
        @PathVariable orderId: String,
        @PathVariable paymentId: String,
        request: HttpServletRequest
    ): Any {
        val payment = paymentService.requirePayment(paymentId)
        if (payment.orderId != orderId || payment.providerReference == null) return notFound(request)
        val message = try {
            val result = verificationService.verifyAndApply(payment)
            "Payment ${payment.providerReference}: ${result.payment.status} (${result.outcome})"
        } catch (e: PaymentGatewayException) {
            "Status check failed: ${describe(e)}"
        }
        return redirectToOrder(orderId, message)
    }

    /** Refunds the full amount of a paid payment through its gateway. */
    @PostMapping("/refund")
    fun refund(
        @PathVariable orderId: String,
        @PathVariable paymentId: String,
        request: HttpServletRequest
    ): Any {
        val payment = paymentService.requirePayment(paymentId)
        if (payment.orderId != orderId) return notFound(request)
        val admin = common.getLoggedUser(request) ?: return unauthorized(request)
        val message = try {
            paymentService.refund(paymentId, admin.id)
            "Payment ${payment.providerReference} was refunded (${payment.amount})."
        } catch (e: PaymentGatewayException) {
            "Refund failed, nothing was changed: ${describe(e)}"
        } catch (e: IllegalStateException) {
            "Refund is not possible: ${e.message}"
        }
        return redirectToOrder(orderId, message)
    }

    private fun describe(e: PaymentGatewayException): String =
        (e as? ComgateApiException)?.documentedCode?.let { "Comgate code ${it.code} - ${it.description}" } ?: (e.message ?: "unknown error")

    private fun redirectToOrder(orderId: String, message: String): String =
        redirect("/admin/orders/$orderId?$PARAM_MESSAGE=" + URLEncoder.encode(message, Charsets.UTF_8))

    companion object {
        const val PARAM_MESSAGE = "paymentMessage"
    }
}
