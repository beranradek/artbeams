package org.xbery.artbeams.web

import net.formio.validation.constraints.EmailValidation
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.banktransfer.domain.BankTransferInstructionsResult
import org.xbery.artbeams.banktransfer.service.BankTransferInstructionsService
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.error.InvalidInputException
import org.xbery.artbeams.common.error.StatusCode
import org.xbery.artbeams.common.error.requireFound
import org.xbery.artbeams.common.seo.StructuredDataGenerator
import org.xbery.artbeams.error.OperationException
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.domain.PaymentConfirmationResult
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.simpleshop.service.SimpleShopApiClient
import org.xbery.artbeams.simpleshop.service.SimpleShopCallbackVerifier
import org.xbery.artbeams.simpleshop.service.SimpleShopPaymentMethodResolver
import org.xbery.artbeams.userproducts.service.UserProductService
import org.xbery.artbeams.users.domain.User
import org.xbery.artbeams.users.service.UserService
import org.xbery.artbeams.users.service.UserSubscriptionService
import jakarta.servlet.http.HttpServletRequest

/**
 * Paid product routes.
 * @author Radek Beran
 */
@Controller
class PaidProductController(
    private val controllerComponents: ControllerComponents,
    private val articleService: ArticleService,
    private val productService: ProductService,
    private val userSubscriptionService: UserSubscriptionService,
    private val userService: UserService,
    private val orderService: OrderService,
    private val userProductService: UserProductService,
    private val simpleShopApiClient: SimpleShopApiClient,
    private val paymentMethodResolver: SimpleShopPaymentMethodResolver,
    private val callbackVerifier: SimpleShopCallbackVerifier,
    private val bankTransferInstructionsService: BankTransferInstructionsService
) : BaseController(controllerComponents) {

    /**
     * Shows order page for given product (with possible details of order/integration of invoicing system).
     * A product that is not for sale is redirected to its detail page.
     */
    @GetMapping("/produkt/{slug}$ORDER_SUB_PATH")
    fun showProductOrder(request: HttpServletRequest, @PathVariable slug: String): Any {
        val product = productService.requireBySlug(slug)
        return if (product.available) {
            renderProductArticle(request, "productArticle", product, product.slug + "-objednavka")
        } else {
            redirect("/produkt/${product.slug}")
        }
    }

    /**
     * "Thank you" page for given product, displayed AFTER confirmation of order form and possible related online
     * payment. This page is also shown in the case when an offline payment (such as bank transfer) should be performed yet,
     * thus it is NOT a page offering access to the paid product.
     * Bank transfer QR code is rendered only for an unpaid order recorded as paid by bank transfer, from real data
     * of the order. Otherwise (e.g. online gateway payment, unknown payment method), a message is shown instead.
     * Reason: SimpleShop redirects a customer who pays online to this page only after the payment, possibly before
     * the payment callback arrives, so the customer must never be asked to transfer money again.
     */
    @GetMapping("/produkt/{slug}/podekovani")
    fun showProductThankYouPage(
        request: HttpServletRequest,
        @PathVariable slug: String,
        @RequestParam(name = PARAM_ORDER_NUMBER, required = false) orderNumber: String?
    ): Any {
        val product = productService.findBySlug(slug) ?: return notFound(request)
        val order = findOrderForThankYouPage(request, product, orderNumber)
        val paymentResult = if (order != null) {
            bankTransferInstructionsService.prepareInstructions(order, "Objednavka ${order.orderNumber} - ${product.title}")
        } else {
            BankTransferInstructionsResult.Unavailable(BankTransferInstructionsService.MSG_ORDER_NOT_FOUND)
        }
        return renderProductArticle(
            request,
            "products/productOrderConfirmed",
            product,
            product.slug + "-podekovani",
            null,
            "bankTransfer" to (paymentResult as? BankTransferInstructionsResult.Available)?.instructions,
            "paymentInfoMessage" to (paymentResult as? BankTransferInstructionsResult.Unavailable)?.userMessage
        )
    }

    /**
     * SimpleShop webhook "Webhook po objednání" - creates order of the product (idempotent).
     * @param simpleShopPaymentMethodId SimpleShop payment method ID chosen by the customer (variable {id_payment_method})
     */
    @GetMapping("/produkt/{slug}/ordered")
    fun createOrder(
        request: HttpServletRequest,
        @PathVariable slug: String,
        @RequestParam(PARAM_MAIL, required = false) mail: String?,
        @RequestParam(PARAM_ORDER_NUMBER, required = false) orderNumber: String?,
        @RequestParam(PARAM_SECRET, required = false) secret: String?,
        @RequestParam(PARAM_PAYMENT_METHOD_ID, required = false) simpleShopPaymentMethodId: String?
    ): ResponseEntity<String> = handleCallback("ordered", slug) {
        callbackVerifier.verifyWebhookSecret(secret)
        val validMail = requireValidMail(mail)
        val validOrderNumber = requireValidOrderNumber(orderNumber)
        val product = productService.requireBySlug(slug)

        val existingOrder = orderService.findByOrderNumber(validOrderNumber)
        if (existingOrder != null) {
            // Reason: SimpleShop may call the webhook repeatedly; the order must not be created twice.
            val user = userService.requireByLogin(normalizeMail(validMail))
            requireOrderItemOfProductAndUser(existingOrder, product, user)
            logger.info("Order $validOrderNumber of product ${product.slug} already exists, ignoring repeated callback")
            return@handleCallback ResponseEntity.ok("Order already exists")
        }

        validateAgainstSimpleShopProduct(product, validOrderNumber)
        if (!product.available) {
            // Reason: The customer already ordered (and possibly paid) in SimpleShop, so the order must not be lost
            logger.warn("Order $validOrderNumber was accepted for product ${product.slug} that is not for sale, check SimpleShop")
        }

        // Creates or updates user (possible new registration can be created). Adds consent to user.
        val user = userSubscriptionService.createOrUpdateUserWithOrderAndConsent(
            null,
            validMail,
            product,
            validOrderNumber,
            OrderState.CONFIRMED,
            paymentMethodResolver.resolveOrderedPaymentMethod(simpleShopPaymentMethodId)
        )

        // Add product to user's library if not already there (access is granted only after payment)
        userProductService.addProductToUserLibrary(user.id, product.id)
        ResponseEntity.ok("Order created")
    }

    /**
     * SimpleShop webhook "Webhook po uhrazení" - confirms payment of the order (idempotent).
     * @param documentId SimpleShop document ID (variable {id}), used for verification of the payment via SimpleShop API
     * @param simpleShopPaymentMethodId SimpleShop payment method ID (variable {id_payment_method})
     */
    @GetMapping("/produkt/{slug}/paid")
    fun updateOrderPaid(
        request: HttpServletRequest,
        @PathVariable slug: String,
        @RequestParam(PARAM_MAIL, required = false) mail: String?,
        @RequestParam(PARAM_ORDER_NUMBER, required = false) orderNumber: String?,
        @RequestParam(PARAM_SECRET, required = false) secret: String?,
        @RequestParam(PARAM_DOCUMENT_ID, required = false) documentId: String?,
        @RequestParam(PARAM_PAYMENT_METHOD_ID, required = false) simpleShopPaymentMethodId: String?
    ): ResponseEntity<String> = handleCallback("paid", slug) {
        callbackVerifier.verifyWebhookSecret(secret)
        val validMail = requireValidMail(mail)
        val validOrderNumber = requireValidOrderNumber(orderNumber)
        val validDocumentId = documentId?.trim()?.takeIf { it.isNotEmpty() }?.also {
            requireInput(SimpleShopApiClient.DOCUMENT_ID_REGEX.matches(it)) { "Invalid parameter $PARAM_DOCUMENT_ID" }
        }
        val product = productService.requireBySlug(slug)
        val user = userService.requireByLogin(normalizeMail(validMail))
        val order = orderService.requireByOrderNumber(validOrderNumber)
        requireOrderItemOfProductAndUser(order, product, user)
        callbackVerifier.verifyPaymentViaApiIfEnabled(validDocumentId, validOrderNumber)

        val paymentMethod = paymentMethodResolver.resolvePaidPaymentMethod(simpleShopPaymentMethodId, order.paymentMethod)
        when (orderService.confirmPayment(order.id, paymentMethod)) {
            PaymentConfirmationResult.CONFIRMED -> {
                ResponseEntity.ok("Order updated as paid")
            }

            PaymentConfirmationResult.CONFIRMED_WITH_PROCESSING_ERROR -> {
                ResponseEntity.ok("Order updated as paid, post-payment processing failed")
            }

            PaymentConfirmationResult.ALREADY_PAID -> {
                ResponseEntity.ok("Order was already paid")
            }

            PaymentConfirmationResult.NOT_PAYABLE -> {
                logger.error("SimpleShop payment callback for order $validOrderNumber in state ${order.state} was not applied")
                ResponseEntity.status(HttpStatus.CONFLICT).body("Order cannot be paid in its current state")
            }
        }
    }

    /**
     * Shows instructions about product retrieval after product payment.
     * Used by invoicing system after the product was paid (customer's browser is redirected here).
     */
    @GetMapping("/produkt/{slug}/doruceni")
    fun showDeliveryInfo(
        request: HttpServletRequest,
        @PathVariable slug: String,
        @RequestParam(PARAM_MAIL, required = false) mail: String?,
        @RequestParam(PARAM_ORDER_NUMBER, required = false) orderNumber: String?,
        @RequestParam(PARAM_SECRET, required = false) secret: String?
    ): Any = tryOrErrorResponse(request) {
        callbackVerifier.verifyDeliveryPageSecret(secret)
        val validMail = requireValidMail(mail)
        val validOrderNumber = requireValidOrderNumber(orderNumber)
        val product = productService.requireBySlug(slug)
        val user = userService.requireByLogin(normalizeMail(validMail))
        val order = orderService.requireByOrderNumber(validOrderNumber)
        requireOrderItemOfProductAndUser(order, product, user)
        renderProductArticle(request, "productArticle", product, product.slug + "-doruceni")
    }

    private fun findOrderForThankYouPage(request: HttpServletRequest, product: Product, orderNumber: String?): Order? {
        val order = if (!orderNumber.isNullOrBlank()) {
            val trimmedOrderNumber = orderNumber.trim()
            if (!ORDER_NUMBER_REGEX.matches(trimmedOrderNumber)) {
                logger.warn("Invalid order number on thank-you page of product ${product.slug}")
                return null
            }
            orderService.findByOrderNumber(trimmedOrderNumber)
        } else {
            findLatestOrderOfLoggedUser(request, product)
        }
        if (order == null) {
            logger.error("Order for thank-you page of product ${product.slug} was not found (order number: $orderNumber)")
            return null
        }
        if (order.items.none { it.productId == product.id }) {
            logger.error("Order ${order.orderNumber} does not contain product ${product.slug}, payment data are not shown")
            return null
        }
        return order
    }

    private fun findLatestOrderOfLoggedUser(request: HttpServletRequest, product: Product): Order? {
        val currentUser = controllerComponents.getLoggedUser(request) ?: return null
        val latestOrderItem = orderService
            .findOrderItemsOfUserAndProduct(currentUser.common.id, product.id)
            .maxByOrNull { it.common.created }
            ?: return null
        return orderService.requireByOrderId(latestOrderItem.orderId)
    }

    private fun validateAgainstSimpleShopProduct(product: Product, orderNumber: String) {
        val simpleShopProductId = product.simpleShopProductId ?: return
        try {
            val simpleShopProduct = simpleShopApiClient.getProduct(simpleShopProductId)
            if (simpleShopProduct == null) {
                throw InvalidInputException("Order validation failed: Product not found in payment system")
            }

            // Validate product name/title matches
            val productMatches = simpleShopProduct.name == product.slug ||
                simpleShopProduct.title?.contains(product.title, ignoreCase = true) == true
            if (!productMatches) {
                logger.warn(
                    "SimpleShop product validation: Product name/title mismatch. " +
                        "Expected slug='${product.slug}' or title containing '${product.title}', " +
                        "but got name='${simpleShopProduct.name}', title='${simpleShopProduct.title}'"
                )
            }

            // Validate price matches (if available in SimpleShop)
            simpleShopProduct.price?.let { simpleShopPrice ->
                if (simpleShopPrice.compareTo(product.price.price) != 0) {
                    logger.warn(
                        "SimpleShop product validation: Price mismatch. " +
                            "Expected ${product.price.price}, but SimpleShop has $simpleShopPrice"
                    )
                }
            }

            logger.info("SimpleShop product validation successful for product $simpleShopProductId, order $orderNumber")
        } catch (e: InvalidInputException) {
            throw e
        } catch (e: Exception) {
            // Don't block the order on validation errors, just log them
            // The invoicing system has already confirmed the order
            logger.error("SimpleShop product validation error for product $simpleShopProductId: ${e.message}", e)
        }
    }

    /**
     * Runs a callback from the invoicing system and maps errors to plain-text HTTP responses.
     * Error messages never contain the provided secret.
     */
    private fun handleCallback(callbackName: String, slug: String, block: () -> ResponseEntity<String>): ResponseEntity<String> =
        try {
            block()
        } catch (e: OperationException) {
            val status = statusCodeToHttpStatus(e.statusCode)
            if (e.statusCode == StatusCode.FORBIDDEN) {
                logger.warn("Rejected SimpleShop '$callbackName' callback for product $slug: ${e.message}")
            } else {
                logger.error("SimpleShop '$callbackName' callback for product $slug failed: ${e.message}", e)
            }
            ResponseEntity.status(status).body(status.toString())
        } catch (e: IllegalArgumentException) {
            logger.error("SimpleShop '$callbackName' callback for product $slug has invalid input: ${e.message}", e)
            ResponseEntity.status(HttpStatus.BAD_REQUEST).body(HttpStatus.BAD_REQUEST.toString())
        } catch (e: Exception) {
            logger.error("SimpleShop '$callbackName' callback for product $slug failed: ${e.message}", e)
            ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(HttpStatus.INTERNAL_SERVER_ERROR.toString())
        }

    private fun requireValidMail(mail: String?): String {
        val trimmed = mail?.trim()
        requireInput(!trimmed.isNullOrEmpty() && trimmed.length <= MAX_MAIL_LENGTH && EmailValidation.isEmail(trimmed)) {
            "Missing or invalid parameter $PARAM_MAIL"
        }
        return trimmed!!
    }

    private fun requireValidOrderNumber(orderNumber: String?): String {
        val trimmed = orderNumber?.trim()
        requireInput(trimmed != null && ORDER_NUMBER_REGEX.matches(trimmed)) {
            "Missing or invalid parameter $PARAM_ORDER_NUMBER"
        }
        return trimmed!!
    }

    private inline fun requireInput(condition: Boolean, lazyMessage: () -> String) {
        if (!condition) throw InvalidInputException(lazyMessage())
    }

    private fun normalizeMail(mail: String): String = mail.lowercase()

    private fun requireOrderItemOfProductAndUser(
        order: Order,
        product: Product,
        user: User
    ) {
        requireFound(order.items.find { it.productId == product.id && it.quantity > 0 && it.createdBy == user.id }) {
            "Order item of user ${user.login} was not found for product ${product.slug} and orderNumber ${order.orderNumber}"
        }
    }

    private fun renderProductArticle(
        request: HttpServletRequest,
        viewName: String,
        product: Product,
        articleSlug: String,
        errorMessage: String? = null,
        vararg args: Pair<String, Any?>
    ): Any {
        val article = articleService.findBySlugPublic(articleSlug)
        return if (article != null) {
            // Checks user device capabilities.
            val userAccessReport = controllerComponents.userAccessService.getUserAccessReport(request)

            val siteUrl = getUrlBase(request).trimEnd('/')
            val xlat = controllerComponents.localisationRepository.getEntries()
            val siteName = xlat["website.name"] ?: "ArtBeams"
            val logoUrl = "$siteUrl${xlat["logo.img.src"] ?: "/media/favicon.ico"}"
            val pageUrl = "$siteUrl/produkt/${product.slug}"

            val structuredDescription =
                when {
                    !product.subtitle.isNullOrBlank() -> product.subtitle!!
                    !article.perex.isNullOrBlank() -> article.perex
                    else -> xlat["website.description"] ?: ""
                }

            val imageUrlRaw = product.image ?: product.listingImage ?: article.image?.let { "/media/$it?size=1200" }
            val imageUrl =
                when {
                    imageUrlRaw.isNullOrBlank() -> null
                    imageUrlRaw.startsWith("http://") || imageUrlRaw.startsWith("https://") -> imageUrlRaw
                    imageUrlRaw.startsWith("/") -> siteUrl + imageUrlRaw
                    else -> "$siteUrl/$imageUrlRaw"
                }

            val productJsonLd =
                StructuredDataGenerator.generateProductJsonLd(
                    product = product,
                    pageUrl = pageUrl,
                    description = structuredDescription,
                    imageUrl = imageUrl,
                    siteName = siteName,
                    logoUrl = logoUrl
                )

            val breadcrumbJsonLd =
                StructuredDataGenerator.generateBreadcrumbJsonLd(
                    listOf(
                        Pair(siteName, siteUrl),
                        Pair(product.title, pageUrl)
                    )
                )

            val params = mapOf(
                "product" to product,
                "article" to article,
                "userAccessReport" to userAccessReport,
                "errorMessage" to errorMessage,
                "productJsonLd" to productJsonLd,
                "breadcrumbJsonLd" to breadcrumbJsonLd
            ) + args.toMap()
            val model = createModel(
                request,
                *params.toList().toTypedArray()
            )
            ModelAndView(viewName, model)
        } else {
            logger.error("Article $articleSlug not found")
            notFound(request)
        }
    }

    companion object {
        const val ORDER_SUB_PATH = "/objednavka"

        const val PARAM_MAIL = "mail"
        const val PARAM_ORDER_NUMBER = "cislo_objednavky"

        /** Name kept for compatibility with existing SimpleShop webhook URLs. */
        const val PARAM_SECRET = "state"
        const val PARAM_DOCUMENT_ID = "id"
        const val PARAM_PAYMENT_METHOD_ID = "id_payment_method"

        private const val MAX_MAIL_LENGTH = 128

        /** Must fit into orders.order_number column. */
        val ORDER_NUMBER_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._/-]{0,19}$")
    }
}
