package org.xbery.artbeams.userproducts.controller

import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.activitylog.service.UserActivityLogService
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.error.ConsentRequiredException
import org.xbery.artbeams.common.error.NotFoundException
import org.xbery.artbeams.common.error.StatusCode
import org.xbery.artbeams.common.error.UnauthorizedException
import org.xbery.artbeams.common.error.requireFound
import org.xbery.artbeams.common.http.storedUserAgent
import org.xbery.artbeams.common.pdf.PdfSigner
import org.xbery.artbeams.common.tasks.service.BackgroundTaskErrors
import org.xbery.artbeams.consents.domain.ConsentType
import org.xbery.artbeams.consents.service.ConsentService
import org.xbery.artbeams.media.repository.MediaRepository
import org.xbery.artbeams.members.controller.MemberSectionController.Companion.MEMBER_SECTION_PATH
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.systemevents.domain.SystemEventType
import org.xbery.artbeams.systemevents.service.SystemEventLogService
import org.xbery.artbeams.userproducts.service.ProductDownloadService
import org.xbery.artbeams.userproducts.service.UserProductService
import org.xbery.artbeams.users.service.UserService
import org.xbery.artbeams.web.FreeProductController
import java.io.ByteArrayOutputStream
import jakarta.servlet.http.HttpServletRequest

/**
 * User product detail.
 *
 * @author Radek Beran
 */
@Controller
class UserProductController(
    private val userProductService: UserProductService,
    private val productService: ProductService,
    private val userService: UserService,
    private val consentService: ConsentService,
    private val orderService: OrderService,
    private val productDownloadService: ProductDownloadService,
    private val mediaRepository: MediaRepository,
    private val pdfSigner: PdfSigner,
    private val activityLogService: UserActivityLogService,
    private val systemEventLogService: SystemEventLogService,
    // TBD RBe: Separate common component/controller
    private val freeProductController: FreeProductController,
    common: ControllerComponents
) : BaseController(common) {

    @GetMapping("$MEMBER_SECTION_PATH/{productSlug}")
    fun userProductDetail(@PathVariable productSlug: String, request: HttpServletRequest): Any {
        val userProduct = userProductService.findUserProductBySlug(productSlug, request) ?: return notFound(request)
        val model = createModel(
            request,
            "userProduct" to userProduct
        )
        return ModelAndView("member/userProduct", model)
    }

    /**
     * Serves binary data of product to user logged in client zone.
     */
    @GetMapping("$MEMBER_SECTION_PATH/{productSlug}/download")
    fun serveProductData(request: HttpServletRequest, @PathVariable productSlug: String): Any = tryOrErrorResponse(request) {
        val ctx = requestToOperationCtx(request)
        var productIdForLog: String? = null
        var userIdForLog: String? = null
        try {
            val login = userService.findCurrentUserLogin() ?: throw NotFoundException("Currently logged user was not found")
            val product = productService.requireBySlug(productSlug)
            productIdForLog = product.id

            val productFileName = requireFound(product.fileName) { "Product $productSlug has no file name" }

            // User must exist and must confirm the consent before he/she can download the product (free or paid)
            val user = userService.requireByLogin(login)
            userIdForLog = user.id

            if (!consentService.hasValidConsent(login, ConsentType.NEWS)) {
                throw ConsentRequiredException(
                    "Uživatel ${user.id} zatím nepotvrdil souhlas s podmínkami, proto nemůže být produkt $productSlug zatím stažen."
                )
            }

            // Check an order (any order) of the product for given user exists
            val orderItems = orderService.findOrderItemsOfUserAndProduct(user.id, product.id)
            if (orderItems.isEmpty()) throw UnauthorizedException("Uživatel ${user.id} si neobjednal produkt ${product.slug}")
            val orders = orderItems.map { orderService.requireByOrderId(it.orderId) }
            if (orders.isEmpty()) throw UnauthorizedException("Objednávka produktu ${product.slug} nebyla nalezena pro uživatele ${user.id}")

            val completedOrders = orders.filter {
                isEligibleForDownload(it, product.priceRegular.isZero())
            }
            if (completedOrders.isEmpty()) {
                throw UnauthorizedException(
                    "Uživatel ${user.id} nezaplatil za produkt ${product.slug}, který vyžaduje provedení platby."
                )
            }
            val completedOrder = completedOrders.first()
            val orderItem = orderItems.first()

            val fileData = requireFound(mediaRepository.findFile(productFileName, null)) {
                "File $productFileName was not found"
            }
            val mediaType = fileData.getMediaType()
            val documentOutputStream = if (MediaType.APPLICATION_PDF == mediaType) {
                pdfSigner.addUserMetadataToPdf(
                    fileData.data,
                    product.title,
                    "Radek Beran", // TBD: Author
                    user.login,
                    user.fullName,
                    completedOrder.orderNumber
                )
            } else {
                val os = ByteArrayOutputStream()
                os.write(fileData.data)
                os
            }

            productDownloadService.recordDownload(user.id, product, orderItem, markShipped = false)
            freeProductController.sendProductDownloadedNotification(product, user)

            // Log product download activity
            try {
                activityLogService.logActivity(
                    userId = user.id,
                    actionType = ActionType.PRODUCT_DOWNLOADED,
                    entityType = EntityType.PRODUCT,
                    entityId = product.id,
                    ipAddress = request.remoteAddr,
                    userAgent = request.storedUserAgent(),
                    details = "Product: ${product.title}, Order: ${completedOrder.orderNumber}"
                )
            } catch (e: Exception) {
                // Don't fail download if logging fails
                logger.error("Failed to log product download activity: ${BackgroundTaskErrors.describe(e)}")
            }

            ResponseEntity
                .ok()
                .contentType(mediaType)
                .contentLength(documentOutputStream.size().toLong())
                .cacheControl(CacheControl.noStore()) // prevent browsers and proxies to cache the request
                .header(
                    HttpHeaders.CONTENT_DISPOSITION,
                    "attachment; filename=" + fileData.filename
                ).body(documentOutputStream.toByteArray())
        } catch (e: Exception) {
            val isExpected = isExpectedDownloadDenial(e)
            if (isExpected) {
                systemEventLogService.logWarn(
                    ctx = ctx,
                    eventType = SystemEventType.PRODUCT_DOWNLOAD_FAILED,
                    message = "Member product download denied (productSlug=$productSlug): ${e.message}",
                    request = request,
                    entityType = "PRODUCT",
                    entityId = productIdForLog ?: productSlug,
                    userId = userIdForLog
                )
            } else {
                systemEventLogService.logError(
                    ctx = ctx,
                    eventType = SystemEventType.PRODUCT_DOWNLOAD_FAILED,
                    message = "Member product download failed (productSlug=$productSlug)",
                    throwable = e,
                    request = request,
                    entityType = "PRODUCT",
                    entityId = productIdForLog ?: productSlug,
                    userId = userIdForLog
                )
            }
            throw e
        }
    }

    companion object {
        /**
         * A free product may be downloaded from an existing order before payment,
         * but a refunded order must never grant download access again.
         */
        internal fun isEligibleForDownload(order: org.xbery.artbeams.orders.domain.Order, isFreeProduct: Boolean): Boolean =
            order.state != org.xbery.artbeams.orders.domain.OrderState.REFUNDED &&
                (order.state.isAfterPayment() || isFreeProduct)
    }

    private fun isExpectedDownloadDenial(e: Exception): Boolean {
        if (e !is org.xbery.artbeams.error.OperationException) return false
        return when (e.statusCode) {
            StatusCode.UNAUTHORIZED,
            StatusCode.BAD_INPUT,
            StatusCode.FORBIDDEN,
            StatusCode.NOT_FOUND
            -> true

            else -> false
        }
    }
}
