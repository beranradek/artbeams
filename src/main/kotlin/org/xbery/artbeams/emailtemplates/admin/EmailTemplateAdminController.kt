package org.xbery.artbeams.emailtemplates.admin

import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.emailtemplates.repository.EmailTemplateRepository
import org.xbery.artbeams.emailtemplates.service.EmailTemplateService
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowRepository
import jakarta.servlet.http.HttpServletRequest

@Controller
@RequestMapping("/admin/email-templates")
class EmailTemplateAdminController(
    private val repository: EmailTemplateRepository,
    private val emailTemplateService: EmailTemplateService,
    private val workflows: EmailWorkflowRepository,
    common: ControllerComponents
) : BaseController(common) {
    @GetMapping fun list(request: HttpServletRequest): ModelAndView = ModelAndView(
        "admin/emailTemplates",
        createModel(
            request,
            "templates" to repository.findAll()
        )
    )

    @PostMapping("/add")
    fun add(request: HttpServletRequest, @RequestParam templateKey: String, @RequestParam subject: String, @RequestParam bodyHtml: String): String {
        emailTemplateService.create(templateKey, subject, bodyHtml, actorId(request))
        return redirect("/admin/email-templates")
    }

    @PostMapping("/{id}/update")
    fun update(request: HttpServletRequest, @PathVariable id: String, @RequestParam subject: String, @RequestParam bodyHtml: String): String {
        emailTemplateService.update(id, subject, bodyHtml, actorId(request))
        return redirect("/admin/email-templates")
    }

    @PostMapping("/{id}/delete")
    fun delete(@PathVariable id: String): String {
        val existing = requireNotNull(repository.findById(id)) { "Email template not found" }
        require(!existing.systemTemplate) { "System email templates cannot be deleted" }
        require(!workflows.isTemplateReferenced(id)) { "E-mail template is used by a workflow or queued delivery and cannot be deleted" }
        repository.delete(id)
        return redirect("/admin/email-templates")
    }

    private fun actorId(request: HttpServletRequest): String = requestToOperationCtx(request).loggedUser?.id ?: "SYSTEM"
}
