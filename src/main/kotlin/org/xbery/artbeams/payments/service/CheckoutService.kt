package org.xbery.artbeams.payments.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.xbery.artbeams.common.form.validation.ChainedEmailValidator
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.payments.domain.Payment
import org.xbery.artbeams.payments.gateway.CheckoutOption
import org.xbery.artbeams.payments.gateway.PaymentGatewayRegistry
import org.xbery.artbeams.payments.gateway.ReturnUrls
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.userproducts.service.UserProductService
import org.xbery.artbeams.users.repository.UserRepository
import org.xbery.artbeams.users.service.UserSubscriptionService

/**
 * Checkout of a paid product with an online payment through a payment gateway.
 *
 * @author Radek Beran
 */
@Service
class CheckoutService(
    private val gatewayRegistry: PaymentGatewayRegistry,
    private val paymentService: PaymentService,
    private val orderService: OrderService,
    private val userSubscriptionService: UserSubscriptionService,
    private val userProductService: UserProductService,
    private val userRepository: UserRepository,
    private val appConfig: AppConfig
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    /** Payment options offered at checkout of the product (empty when no gateway is enabled or product is free). */
    fun checkoutOptions(product: Product): List<CheckoutOption> =
        if (product.price.isZero() || !gatewayRegistry.anyGatewayEnabled()) emptyList() else gatewayRegistry.checkoutOptions()

    /**
     * Validates the checkout input.
     * @return list of error message keys (empty when valid)
     */
    fun validate(input: CheckoutInput): List<String> {
        val errors = mutableListOf<String>()
        val email = input.email.trim()
        if (email.isEmpty() || email.length > MAX_EMAIL_LENGTH || !ChainedEmailValidator.isValidEmail(email)) {
            errors += ERROR_EMAIL
        }
        val fullName = input.fullName.trim()
        if (fullName.length < MIN_NAME_LENGTH || fullName.length > MAX_NAME_LENGTH) {
            errors += ERROR_NAME
        }
        if (!input.termsAccepted) {
            errors += ERROR_TERMS
        }
        val method = input.method
        if (method == null || gatewayRegistry.findOnlineOption(method) == null) {
            errors += ERROR_METHOD
        }
        return errors
    }

    /**
     * Creates the order (state CREATED, unpaid) and starts the online payment.
     * The product is added to the user's library; access is granted only after the payment is confirmed.
     * @return started payment with the hosted payment page URL
     */
    fun startCheckout(product: Product, input: CheckoutInput): CheckoutResult {
        val errors = validate(input)
        require(errors.isEmpty()) { "Invalid checkout input: $errors" }
        require(!product.price.isZero()) { "Product ${product.slug} is free" }
        val method = requireNotNull(input.method)
        val email = input.email.trim()
        val fullName = input.fullName.trim()

        val orderNumber = orderService.generateOrderNumber()
        val user = userSubscriptionService.createOrUpdateUserWithOrderAndConsent(
            fullName,
            email,
            product,
            orderNumber,
            OrderState.CREATED,
            method
        )
        userProductService.addProductToUserLibrary(user.id, product.id)
        val order = orderService.requireByOrderNumber(orderNumber)
        logger.info("Checkout of product ${product.slug}: order $orderNumber created, method $method")
        val payment = paymentService.startPayment(order, product, method, PaymentCustomer(user.login, fullName), returnUrls())
        return CheckoutResult(order, payment)
    }

    /**
     * Starts a new payment attempt of an existing unpaid order (e.g. after a cancelled payment).
     */
    fun retryPayment(order: Order, product: Product, method: PaymentMethod): CheckoutResult {
        require(order.state.isPayable()) { "Order ${order.orderNumber} cannot be paid" }
        require(gatewayRegistry.findOnlineOption(method) != null) { "Payment method $method is not offered" }
        val user = requireNotNull(userRepository.findById(order.common.createdBy)) { "Owner of order ${order.id} not found" }
        val fullName = user.fullName.trim().ifEmpty { user.login }
        val payment = paymentService.startPayment(order, product, method, PaymentCustomer(user.login, fullName), returnUrls())
        return CheckoutResult(order, payment)
    }

    /**
     * Return URLs of the payment gateway. Built from configured web.baseUrl, never from the request Host header
     * (a forged Host must not redirect the payer elsewhere). Comgate replaces ${'$'}{id} and ${'$'}{refId}.
     */
    fun returnUrls(): ReturnUrls {
        val base = appConfig.requireConfig(WEB_BASE_URL_KEY).trimEnd('/')
        val url = "$base$RESULT_PATH?id=\${id}&refId=\${refId}"
        return ReturnUrls(paid = url, cancelled = url, pending = url)
    }

    companion object {
        const val RESULT_PATH = "/platba/vysledek"
        const val WEB_BASE_URL_KEY = "web.baseUrl"
        const val ERROR_EMAIL = "checkout.error.email"
        const val ERROR_NAME = "checkout.error.name"
        const val ERROR_TERMS = "checkout.error.terms"
        const val ERROR_METHOD = "checkout.error.method"
        const val ERROR_PAYMENT = "checkout.error.payment"
        const val ERROR_CAPTCHA = "checkout.error.captcha"
        private const val MAX_EMAIL_LENGTH = 254
        private const val MIN_NAME_LENGTH = 2
        private const val MAX_NAME_LENGTH = 100
    }
}

/**
 * Data entered by the customer at checkout.
 */
data class CheckoutInput(
    val email: String,
    val fullName: String,
    val method: PaymentMethod?,
    val termsAccepted: Boolean
) {
    override fun toString(): String = "CheckoutInput(method=$method, termsAccepted=$termsAccepted)"
}

/**
 * Created (or reused) order and the started payment.
 */
data class CheckoutResult(
    val order: Order,
    val payment: Payment
)
