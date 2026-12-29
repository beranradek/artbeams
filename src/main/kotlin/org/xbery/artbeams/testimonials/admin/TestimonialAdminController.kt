package org.xbery.artbeams.testimonials.admin

import net.formio.FormData
import net.formio.FormMapping
import net.formio.validation.ValidationResult
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.form.SpringHttpServletRequestParams
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.repository.ProductRepository
import org.xbery.artbeams.testimonials.domain.EditedTestimonial
import org.xbery.artbeams.testimonials.service.TestimonialService
import jakarta.servlet.http.HttpServletRequest

/**
 * Administration of testimonials of one product.
 * @author Radek Beran
 */
@Controller
@RequestMapping("/admin/products/{productId}/testimonials")
class TestimonialAdminController(
    private val testimonialService: TestimonialService,
    private val productRepository: ProductRepository,
    common: ControllerComponents
) : BaseController(common) {
    private val tplBasePath = "admin/testimonials"
    private val editFormDef: FormMapping<EditedTestimonial> = TestimonialForm.definition

    @GetMapping
    fun list(request: HttpServletRequest, @PathVariable productId: String): Any = tryOrErrorResponse(request) {
        val model = createModel(
            request,
            "product" to productRepository.requireById(productId),
            "testimonials" to testimonialService.findAll(productId),
            "emptyId" to AssetAttributes.EMPTY_ID
        )
        ModelAndView("$tplBasePath/testimonialList", model)
    }

    @GetMapping("/{id}/edit")
    fun editForm(request: HttpServletRequest, @PathVariable productId: String, @PathVariable id: String): Any = tryOrErrorResponse(request) {
        val product = productRepository.requireById(productId)
        val edited = if (id == AssetAttributes.EMPTY_ID) {
            // A new testimonial goes to the end.
            EditedTestimonial.new((testimonialService.findAll(productId).maxOfOrNull { it.sortOrder } ?: 0) + 1)
        } else {
            testimonialService.requireTestimonial(productId, id).toEdited()
        }
        renderEditForm(request, product, edited)
    }

    @PostMapping("/save")
    fun save(request: HttpServletRequest, @PathVariable productId: String): Any = tryOrErrorResponse(request) {
        val product = productRepository.requireById(productId)
        val formData = editFormDef.bind(SpringHttpServletRequestParams(request))
        val problems = testimonialService.validate(formData.data)
        if (problems.isNotEmpty()) {
            renderEditForm(request, product, formData.data, problems)
        } else {
            testimonialService.save(productId, formData.data, requestToOperationCtx(request))
            redirectToList(productId)
        }
    }

    @PostMapping("/{id}/published")
    fun setPublished(
        request: HttpServletRequest,
        @PathVariable productId: String,
        @PathVariable id: String,
        @RequestParam("value") value: Boolean
    ): Any = tryOrErrorResponse(request) {
        testimonialService.setPublished(productId, id, value, requestToOperationCtx(request))
        redirectToList(productId)
    }

    @PostMapping("/{id}/delete")
    fun delete(request: HttpServletRequest, @PathVariable productId: String, @PathVariable id: String): Any = tryOrErrorResponse(request) {
        testimonialService.delete(productId, id)
        redirectToList(productId)
    }

    private fun redirectToList(productId: String) = redirect("/admin/products/$productId/testimonials")

    private fun renderEditForm(
        request: HttpServletRequest,
        product: Product,
        edited: EditedTestimonial,
        problems: List<String> = emptyList()
    ): Any {
        val model = createModel(
            request,
            "product" to product,
            "editForm" to editFormDef.fill(FormData(edited, ValidationResult.empty)),
            "problems" to problems
        )
        return ModelAndView("$tplBasePath/testimonialEdit", model)
    }
}
