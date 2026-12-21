package org.xbery.artbeams.emailworkflows.admin

import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.util.HtmlUtils
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.error.requireFound
import org.xbery.artbeams.emailtemplates.repository.EmailTemplateRepository
import org.xbery.artbeams.emailtemplates.service.EmailTemplateMailer
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflow
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowInput
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowStepInput
import org.xbery.artbeams.emailworkflows.service.EmailSeriesMessage
import org.xbery.artbeams.emailworkflows.service.EmailWorkflowService
import org.xbery.artbeams.products.service.ProductService
import jakarta.servlet.http.HttpServletRequest

@Controller
@RequestMapping("/admin/email-workflows")
class EmailWorkflowAdminController(
    private val workflows: EmailWorkflowService,
    private val products: ProductService,
    private val templates: EmailTemplateRepository,
    private val mailer: EmailTemplateMailer,
    common: ControllerComponents
) : BaseController(common) {
    @GetMapping
    fun list(request: HttpServletRequest): ModelAndView = listPage(request, null)

    @PostMapping("/add")
    fun add(
        request: HttpServletRequest,
        @RequestParam productId: String,
        @RequestParam name: String,
        @RequestParam(defaultValue = "false") active: Boolean,
        @RequestParam trigger: String,
        @RequestParam timeZone: String,
        @RequestParam templateId: List<String>,
        @RequestParam delayDays: List<Int>,
        @RequestParam delayMinutes: List<Int>
    ): Any = withValidation(request) {
        val input = toInput(productId, name, active, trigger, timeZone, templateId, delayDays, sendTimes(request), delayMinutes)
        workflows.create(input, actorId(request))
        redirect("/admin/email-workflows")
    }

    @PostMapping("/{id}/update")
    fun update(
        request: HttpServletRequest,
        @PathVariable id: String,
        @RequestParam productId: String,
        @RequestParam name: String,
        @RequestParam(defaultValue = "false") active: Boolean,
        @RequestParam trigger: String,
        @RequestParam timeZone: String,
        @RequestParam templateId: List<String>,
        @RequestParam delayDays: List<Int>,
        @RequestParam delayMinutes: List<Int>
    ): Any = withValidation(request) {
        val input = toInput(productId, name, active, trigger, timeZone, templateId, delayDays, sendTimes(request), delayMinutes)
        workflows.update(id, input, actorId(request))
        redirect("/admin/email-workflows")
    }

    @PostMapping("/{id}/delete")
    fun delete(request: HttpServletRequest, @PathVariable id: String): Any = withValidation(request) {
        workflows.delete(id)
        redirect("/admin/email-workflows")
    }

    /** Shows a workflow e-mail template as a recipient would see it, with sample values and the unsubscribe footer. */
    @GetMapping("/preview/{templateId}")
    fun preview(@PathVariable templateId: String): ResponseEntity<String> {
        val template = requireFound(templates.findById(templateId)) { "E-mail template not found" }
        val email = mailer.render(template, PREVIEW_VARIABLES, EmailSeriesMessage.withUnsubscribeFooter(template.bodyHtml))
        val html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>${HtmlUtils.htmlEscape(email.subject)}</title></head>" +
            "<body style=\"max-width:720px;margin:24px auto;font-family:sans-serif\">" +
            "<p style=\"color:#555\">Subject: <strong>${HtmlUtils.htmlEscape(email.subject)}</strong></p><hr/>" +
            email.bodyHtml +
            "</body></html>"
        return ResponseEntity.ok().contentType(MediaType(MediaType.TEXT_HTML, Charsets.UTF_8)).body(html)
    }

    private fun toInput(
        productId: String,
        name: String,
        active: Boolean,
        trigger: String,
        timeZone: String,
        templateIds: List<String>,
        delayDays: List<Int>,
        sendTimes: List<String>,
        delayMinutes: List<Int>
    ): EmailWorkflowInput {
        require(setOf(delayDays.size, sendTimes.size, delayMinutes.size) == setOf(templateIds.size)) {
            "At least one complete workflow step is required"
        }
        val steps = templateIds.indices.map { i -> EmailWorkflowStepInput(templateIds[i], delayDays[i], sendTimes[i], delayMinutes[i]) }
        return EmailWorkflowInput(productId, name, active, trigger, timeZone, steps)
    }

    private fun listPage(request: HttpServletRequest, error: String?): ModelAndView = ModelAndView(
        "admin/emailWorkflows",
        createModel(
            request,
            "workflows" to workflows.findAll(),
            "products" to products.findProducts(),
            "templates" to templates.findAll().filterNot { it.systemTemplate },
            "defaultTimeZone" to EmailWorkflow.DEFAULT_TIME_ZONE.id,
            "error" to error.orEmpty()
        ),
        if (error == null) HttpStatus.OK else HttpStatus.BAD_REQUEST
    )

    /** Shows a validation failure (IllegalArgumentException from the service) above the workflow forms. */
    private fun withValidation(request: HttpServletRequest, action: () -> String): Any = try {
        action()
    } catch (e: IllegalArgumentException) {
        logger.warn("Invalid e-mail workflow input: {}", e.message)
        listPage(request, e.message ?: "Invalid input")
    }

    // Reason: Spring converts a single empty request parameter to an empty list, but an empty send time is a valid value.
    private fun sendTimes(request: HttpServletRequest): List<String> = request.getParameterValues("sendTime")?.toList().orEmpty()

    private fun actorId(request: HttpServletRequest): String = requestToOperationCtx(request).loggedUser?.id ?: "SYSTEM"

    companion object {
        private val PREVIEW_VARIABLES = mapOf(
            "firstName" to "Jana",
            "lastName" to "Nováková",
            "fullName" to "Jana Nováková",
            "email" to "jana@example.com",
            "productTitle" to "Ukázkový produkt",
            EmailSeriesMessage.UNSUBSCRIBE_URL_VARIABLE to "#unsubscribe-preview"
        )
    }
}
