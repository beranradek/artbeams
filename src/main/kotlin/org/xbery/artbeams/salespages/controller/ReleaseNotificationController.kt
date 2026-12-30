package org.xbery.artbeams.salespages.controller

import net.formio.FormData
import net.formio.servlet.ServletRequestParams
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.blocks.domain.BLOCKS_EDITOR
import org.xbery.artbeams.common.antispam.recaptcha.service.RecaptchaService
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.form.FormErrors
import org.xbery.artbeams.common.tasks.service.BackgroundTaskErrors
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.salespages.domain.Offer
import org.xbery.artbeams.salespages.service.ReleaseNotificationResult
import org.xbery.artbeams.salespages.service.ReleaseNotificationService
import org.xbery.artbeams.salespages.service.SalesPageService
import jakarta.servlet.http.HttpServletRequest

/**
 * Form for visitors who want a message when a product is released, and the confirmation of their e-mail address.
 * @author Radek Beran
 */
@Controller
class ReleaseNotificationController(
    private val productService: ProductService,
    private val articleService: ArticleService,
    private val salesPageService: SalesPageService,
    private val recaptchaService: RecaptchaService,
    private val releaseNotificationService: ReleaseNotificationService,
    common: ControllerComponents
) : BaseController(common) {

    @PostMapping("/produkt/{slug}/upozornit")
    fun subscribe(request: HttpServletRequest, @PathVariable slug: String): Any {
        val product = productService.findBySlug(slug) ?: return notFound(request)
        val offer = findOffer(product)
        // Reason: the sale could start after the visitor opened the page. The new page shows what is possible now.
        if (offer?.notification == null) return ajaxRedirect("/produkt/${product.slug}")

        val formData = ReleaseNotificationForm.definition.bind(ServletRequestParams(request))
        if (!formData.isValid) return formResponse(request, product, offer, formData)
        val recaptchaResult = recaptchaService.verifyRecaptcha(request)
        if (!recaptchaResult.success) {
            logger.warn("Captcha token was incorrect, score=${recaptchaResult.score}, for release notification of product ${product.slug}")
            return formResponse(request, product, offer, FormErrors.formDataWithCaptchaInvalidError(formData))
        }
        return try {
            val accepted = releaseNotificationService.request(product, formData.data.email, request.remoteAddr)
            formResponse(request, product, offer, if (accepted) null else FormErrors.formDataWithInternalError(formData))
        } catch (ex: Exception) {
            logger.error("Error in release notification of product ${product.slug}: ${BackgroundTaskErrors.stackTrace(ex)}")
            formResponse(request, product, offer, FormErrors.formDataWithInternalError(formData))
        }
    }

    /** Only shows a button. Reason: scanners of mail servers open links, they must not confirm the address. */
    @GetMapping("/produkt/{slug}/upozornit/potvrdit")
    fun showConfirmation(request: HttpServletRequest, @PathVariable slug: String, @RequestParam(defaultValue = "") token: String): Any =
        tryOrErrorResponse(request) {
            val product = productService.requireBySlug(slug)
            if (findOffer(product)?.notification == null) {
                redirect("/produkt/${product.slug}")
            } else {
                val state = if (releaseNotificationService.isValid(product, token)) ConfirmationState.QUESTION else ConfirmationState.INVALID
                confirmationPage(request, product, token, state)
            }
        }

    @PostMapping("/produkt/{slug}/upozornit/potvrdit")
    fun confirm(request: HttpServletRequest, @PathVariable slug: String, @RequestParam(defaultValue = "") token: String): Any =
        tryOrErrorResponse(request) {
            val product = productService.requireBySlug(slug)
            val notification = findOffer(product)?.notification
            if (notification == null) {
                redirect("/produkt/${product.slug}")
            } else {
                val state = try {
                    when (releaseNotificationService.confirm(product, token, notification.mailingGroupId, request.remoteAddr)) {
                        ReleaseNotificationResult.DONE -> ConfirmationState.DONE
                        ReleaseNotificationResult.INVALID -> ConfirmationState.INVALID
                        ReleaseNotificationResult.REFUSED -> ConfirmationState.REFUSED
                    }
                } catch (ex: Exception) {
                    logger.error("Error in confirmation of release notification of product ${product.slug}: ${BackgroundTaskErrors.stackTrace(ex)}")
                    ConfirmationState.FAILED
                }
                confirmationPage(request, product, token, state)
            }
        }

    private fun confirmationPage(request: HttpServletRequest, product: Product, token: String, state: ConfirmationState) = ModelAndView(
        "salespages/releaseNotificationConfirmation",
        createModel(
            request,
            "product" to product,
            "token" to token,
            "state" to state.name,
            "actionPath" to ReleaseNotificationService.confirmationPath(product)
        )
    )

    private enum class ConfirmationState { QUESTION, DONE, INVALID, REFUSED, FAILED }

    private fun findOffer(product: Product): Offer? = articleService
        .findBySlugPublic(product.slug)
        ?.takeIf { it.editor == BLOCKS_EDITOR }
        ?.let { salesPageService.findOffer(product, it.bodyEdited) }

    /** @param formData null when the form was sent and visitors should see only the final message */
    private fun formResponse(
        request: HttpServletRequest,
        product: Product,
        offer: Offer,
        formData: FormData<ReleaseNotificationFormData>?
    ): ResponseEntity<String> = ajaxResponse(
        ModelAndView(
            "salespages/releaseNotificationContent",
            createModel(
                request,
                "product" to product,
                "offer" to offer,
                ReleaseNotificationForm.MODEL_NAME to formData?.let(ReleaseNotificationForm.definition::fill)
            )
        )
    )
}
