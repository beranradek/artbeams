package org.xbery.artbeams.payments.controller

import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.servlet.mvc.support.RedirectAttributes
import org.xbery.artbeams.common.antispam.recaptcha.service.RecaptchaService
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.payments.comgate.api.ComgateApiClient
import org.xbery.artbeams.payments.domain.Payment
import org.xbery.artbeams.payments.domain.PaymentProvider
import org.xbery.artbeams.payments.domain.PaymentStatus
import org.xbery.artbeams.payments.service.CheckoutInput
import org.xbery.artbeams.payments.service.CheckoutService
import org.xbery.artbeams.payments.service.PaymentService
import org.xbery.artbeams.payments.service.PaymentVerificationService
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.web.PaidProductController
import java.time.Clock
import java.time.Duration
import java.time.Instant
import jakarta.servlet.http.HttpServletRequest

/**
 * Checkout with an online payment through a payment gateway and the return page from the gateway.
 *
 * @author Radek Beran
 */
@Controller
class PaymentCheckoutController(
    private val controllerComponents: ControllerComponents,
    private val productService: ProductService,
    private val orderService: OrderService,
    private val checkoutService: CheckoutService,
    private val paymentService: PaymentService,
    private val verificationService: PaymentVerificationService,
    private val recaptchaService: RecaptchaService,
    private val clock: Clock
) : BaseController(controllerComponents) {

    /**
     * Creates the order and redirects the customer to the hosted payment page of the gateway.
     * Errors return the customer to the order page with the entered values.
     */
    @PostMapping("/produkt/{slug}${PaidProductController.ORDER_SUB_PATH}/platba")
    fun checkout(
        request: HttpServletRequest,
        @PathVariable slug: String,
        @RequestParam(PARAM_EMAIL, required = false) email: String?,
        @RequestParam(PARAM_FULL_NAME, required = false) fullName: String?,
        @RequestParam(PARAM_METHOD, required = false) method: String?,
        @RequestParam(PARAM_TERMS, required = false) terms: String?,
        redirectAttributes: RedirectAttributes
    ): Any {
        val product = productService.findBySlug(slug) ?: return notFound(request)
        val input = CheckoutInput(
            email = email.orEmpty().take(MAX_INPUT_LENGTH),
            fullName = fullName.orEmpty().take(MAX_INPUT_LENGTH),
            method = parseMethod(method),
            termsAccepted = terms != null
        )
        val orderPagePath = orderPagePath(product)
        val errors = checkoutService.validate(input).toMutableList()
        if (errors.isEmpty() && !recaptchaService.verifyRecaptcha(request).success) {
            logger.warn("Checkout of ${product.slug} rejected by reCAPTCHA")
            errors += CheckoutService.ERROR_CAPTCHA
        }
        if (errors.isNotEmpty()) {
            return backToOrderPage(redirectAttributes, orderPagePath, input, errors)
        }
        return try {
            val result = checkoutService.startCheckout(product, input)
            rememberOrderInSession(request, result.order)
            redirect(requireNotNull(result.payment.redirectUrl))
        } catch (e: Exception) {
            logger.error("Checkout of product ${product.slug} failed: ${e.javaClass.simpleName} ${e.message}")
            backToOrderPage(redirectAttributes, orderPagePath, input, listOf(CheckoutService.ERROR_PAYMENT))
        }
    }

    /**
     * Starts a new payment attempt of an unpaid order created in this browser session (or owned by the logged user).
     */
    @PostMapping("/platba/{orderNumber}/znovu")
    fun retry(
        request: HttpServletRequest,
        @PathVariable orderNumber: String,
        @RequestParam(PARAM_METHOD, required = false) method: String?
    ): Any {
        val order = orderService.findByOrderNumber(orderNumber) ?: return notFound(request)
        if (!canManageOrder(request, order)) return notFound(request)
        val product = productOfOrder(order) ?: return notFound(request)
        val paymentMethod = parseMethod(method) ?: return badRequest(request)
        return try {
            val result = checkoutService.retryPayment(order, product, paymentMethod)
            redirect(requireNotNull(result.payment.redirectUrl))
        } catch (e: Exception) {
            logger.error("Repeated payment of order $orderNumber failed: ${e.javaClass.simpleName} ${e.message}")
            redirect(orderPagePath(product) + "?" + PARAM_ERROR + "=1")
        }
    }

    /**
     * Return page from the payment gateway. Query parameters only identify the payment; the state shown is
     * always verified server-side with the provider and never taken from the URL.
     */
    @GetMapping(CheckoutService.RESULT_PATH)
    fun showResult(
        request: HttpServletRequest,
        @RequestParam("id", required = false) transId: String?,
        @RequestParam("refId", required = false) refId: String?
    ): Any {
        if (transId.isNullOrBlank() || !ComgateApiClient.isValidTransId(transId)) return notFound(request)
        val payment = paymentService.findByProviderReference(PaymentProvider.COMGATE, transId) ?: return notFound(request)
        val order = orderService.requireByOrderId(payment.orderId)
        if (refId != null && refId != order.orderNumber) return notFound(request)
        val product = productOfOrder(order) ?: return notFound(request)

        val verified = verifyIfNeeded(payment)
        val currentOrder = orderService.requireByOrderId(order.id)
        val canRetry = (verified.status == PaymentStatus.CANCELLED || verified.status == PaymentStatus.FAILED) &&
            currentOrder.state.isPayable() &&
            canManageOrder(request, currentOrder)
        val model = createModel(
            request,
            "product" to product,
            "orderNumber" to order.orderNumber,
            "paymentStatus" to verified.status.name,
            "orderPaid" to currentOrder.state.isAfterPayment(),
            "canRetry" to canRetry,
            "retryOptions" to if (canRetry) checkoutService.checkoutOptions(product).filter { it.provider != null } else emptyList(),
            "orderPagePath" to orderPagePath(product)
        )
        return ModelAndView("payments/paymentResult", model)
    }

    /**
     * Verifies the payment with the provider unless it is final or was checked a moment ago.
     * Reason: the page can be reloaded or opened by anybody knowing the transaction id; this limits provider calls.
     */
    private fun verifyIfNeeded(payment: Payment): Payment {
        val checked = payment.statusChecked
        val recentlyChecked = checked != null && checked.plus(MIN_CHECK_INTERVAL).isAfter(Instant.now(clock))
        if (payment.status.isFinal || payment.status == PaymentStatus.PAID || recentlyChecked) return payment
        return try {
            verificationService.verifyAndApply(payment).payment
        } catch (e: Exception) {
            logger.warn("Verification of payment ${payment.providerReference} on return page failed: ${e.message}")
            payment
        }
    }

    private fun backToOrderPage(
        redirectAttributes: RedirectAttributes,
        orderPagePath: String,
        input: CheckoutInput,
        errors: List<String>
    ): String {
        redirectAttributes.addFlashAttribute("checkoutErrors", errors)
        redirectAttributes.addFlashAttribute("checkoutEmail", input.email)
        redirectAttributes.addFlashAttribute("checkoutFullName", input.fullName)
        redirectAttributes.addFlashAttribute("checkoutMethod", input.method?.name)
        return redirect("$orderPagePath#$CHECKOUT_ANCHOR")
    }

    private fun rememberOrderInSession(request: HttpServletRequest, order: Order) {
        val session = request.getSession(true)

        @Suppress("UNCHECKED_CAST")
        val orderNumbers = (session.getAttribute(SESSION_ORDERS) as? Set<String>).orEmpty()
        session.setAttribute(SESSION_ORDERS, (orderNumbers + order.orderNumber).toList().takeLast(MAX_SESSION_ORDERS).toSet())
    }

    /** True if the order was created in this browser session or belongs to the logged-in user. */
    private fun canManageOrder(request: HttpServletRequest, order: Order): Boolean {
        @Suppress("UNCHECKED_CAST")
        val sessionOrders = (request.getSession(false)?.getAttribute(SESSION_ORDERS) as? Set<String>).orEmpty()
        if (order.orderNumber in sessionOrders) return true
        val user = controllerComponents.getLoggedUser(request) ?: return false
        return user.id == order.common.createdBy
    }

    private fun productOfOrder(order: Order): Product? {
        val productId = order.items.firstOrNull()?.productId ?: return null
        return productService.findById(productId)
    }

    private fun parseMethod(value: String?): PaymentMethod? = PaymentMethod.entries.find { it.name == value }

    private fun orderPagePath(product: Product): String = "/produkt/${product.slug}${PaidProductController.ORDER_SUB_PATH}"

    companion object {
        const val PARAM_EMAIL = "email"
        const val PARAM_FULL_NAME = "fullName"
        const val PARAM_METHOD = "method"
        const val PARAM_TERMS = "terms"
        const val PARAM_ERROR = "chyba_platby"
        const val CHECKOUT_ANCHOR = "platba"
        private const val SESSION_ORDERS = "payments.checkoutOrders"
        private const val MAX_SESSION_ORDERS = 10
        private const val MAX_INPUT_LENGTH = 300
        private val MIN_CHECK_INTERVAL: Duration = Duration.ofSeconds(5)
    }
}
