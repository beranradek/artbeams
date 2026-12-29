package org.xbery.artbeams.products.controller

import net.formio.FormData
import net.formio.validation.ValidationResult
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.common.access.domain.EntityKey
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.error.requireFound
import org.xbery.artbeams.mailing.controller.SubscriptionForm
import org.xbery.artbeams.mailing.controller.SubscriptionFormData
import org.xbery.artbeams.products.service.ProductPageService
import org.xbery.artbeams.products.service.ProductService
import jakarta.servlet.http.HttpServletRequest

/**
 * Public detail page of a product, free or paid.
 * @author Radek Beran
 */
@Controller
class ProductPageController(
    private val controllerComponents: ControllerComponents,
    private val productService: ProductService,
    private val productPageService: ProductPageService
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
            val model = createModel(
                request,
                *page.toModel(),
                "subscriptionFormMapping" to SubscriptionForm.definition.fill(FormData(SubscriptionFormData.Empty, ValidationResult.empty)),
                "userAccessReport" to controllerComponents.userAccessService.saveUserAccess(entityKey, request)
            )
            ModelAndView(if (product.price.isZero()) "productArticle" else "productSalesPage", model)
        }
    }
}
