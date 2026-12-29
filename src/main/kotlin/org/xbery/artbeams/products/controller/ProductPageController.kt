package org.xbery.artbeams.products.controller

import net.formio.FormData
import net.formio.validation.ValidationResult
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.blocks.domain.BLOCKS_EDITOR
import org.xbery.artbeams.common.access.domain.EntityKey
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.error.requireFound
import org.xbery.artbeams.mailing.controller.SubscriptionForm
import org.xbery.artbeams.mailing.controller.SubscriptionFormData
import org.xbery.artbeams.products.service.ProductPageService
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.salespages.controller.ReleaseNotificationForm
import org.xbery.artbeams.salespages.service.SalesBlockTypes
import org.xbery.artbeams.salespages.service.SalesPageService
import jakarta.servlet.http.HttpServletRequest

/**
 * Public detail page of a product, free or paid.
 * @author Radek Beran
 */
@Controller
class ProductPageController(
    private val controllerComponents: ControllerComponents,
    private val productService: ProductService,
    private val productPageService: ProductPageService,
    private val salesPageService: SalesPageService
) : BaseController(controllerComponents) {

    @GetMapping("/produkt/{slug}")
    fun productDetail(request: HttpServletRequest, @PathVariable slug: String): Any = tryOrErrorResponse(request) {
        val product = requireFound(productService.findBySlug(slug)) { "Product $slug was not found" }
        val page = productPageService.findPageWithFaqs(product, product.slug, getUrlBase(request))
        if (page == null) {
            logger.error("Article ${product.slug} not found")
            notFound(request)
        } else {
            val entityKey = EntityKey.fromClassAndId(Article::class.java, page.article.id)
            val salesPage = if (page.article.editor == BLOCKS_EDITOR) {
                salesPageService.createPage(product, page.article.bodyEdited, !page.faqs.isNullOrEmpty())
            } else {
                null
            }
            // Reason: search engines want only questions that visitors can see.
            val shownPage = if (salesPage?.hasSection(SalesBlockTypes.FAQ) == false) page.copy(faqJsonLd = null) else page
            val model = createModel(
                request,
                *shownPage.toModel(),
                "salesPage" to salesPage,
                ReleaseNotificationForm.MODEL_NAME to ReleaseNotificationForm.empty(),
                "subscriptionFormMapping" to SubscriptionForm.definition.fill(FormData(SubscriptionFormData.Empty, ValidationResult.empty)),
                "userAccessReport" to controllerComponents.userAccessService.saveUserAccess(entityKey, request)
            )
            val template = when {
                salesPage != null -> "salespages/salesPage"
                product.price.isZero() -> "productArticle"
                else -> "productSalesPage"
            }
            ModelAndView(template, model)
        }
    }
}
