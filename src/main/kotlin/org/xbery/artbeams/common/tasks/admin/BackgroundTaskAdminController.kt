package org.xbery.artbeams.common.tasks.admin

import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.servlet.mvc.support.RedirectAttributes
import org.springframework.web.util.UriComponentsBuilder
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskStatus
import org.xbery.artbeams.common.tasks.service.BackgroundTaskAdminService
import jakarta.servlet.http.HttpServletRequest

/** Administration of the shared queue of background tasks. Access is limited to administrators in SecurityConfig (/admin). */
@Controller
@RequestMapping(BackgroundTaskAdminController.PATH)
class BackgroundTaskAdminController(
    private val taskService: BackgroundTaskAdminService,
    private val common: ControllerComponents
) : BaseController(common) {

    @GetMapping
    fun list(
        request: HttpServletRequest,
        @RequestParam(defaultValue = "0") offset: Int,
        @RequestParam(defaultValue = "50") limit: Int,
        @RequestParam(defaultValue = "") kind: String,
        @RequestParam(defaultValue = "") status: String
    ): Any = tryOrErrorResponse(request) {
        val overview = taskService.findTasks(
            Pagination(offset.coerceAtLeast(0), limit.coerceIn(1, MAX_LIMIT)),
            kind.ifBlank { null },
            status.ifBlank { null }?.let(BackgroundTaskStatus::valueOf)
        )
        val model = createModel(
            request,
            "resultPage" to overview.resultPage,
            "kinds" to overview.kinds,
            "statuses" to BackgroundTaskStatus.entries.map { it.name },
            "selectedKind" to kind,
            "selectedStatus" to status
        )
        ModelAndView("admin/backgroundTasks/backgroundTaskList", model)
    }

    @PostMapping("/{id}/restart")
    fun restart(
        request: HttpServletRequest,
        redirectAttributes: RedirectAttributes,
        @PathVariable id: String,
        @RequestParam(defaultValue = "") kind: String,
        @RequestParam(defaultValue = "") status: String
    ): Any = tryOrErrorResponse(request) {
        val admin = common.getLoggedUser(request) ?: return@tryOrErrorResponse unauthorized(request)
        val message = if (taskService.restartFailed(id, admin.id)) {
            "The task was started again with all attempts. Reload the page in a while to see the result."
        } else {
            "The task was not started again, because it is not failed any more."
        }
        redirectToList(redirectAttributes, message, kind, status)
    }

    @PostMapping("/{id}/cancel")
    fun cancel(
        request: HttpServletRequest,
        redirectAttributes: RedirectAttributes,
        @PathVariable id: String,
        @RequestParam(defaultValue = "") kind: String,
        @RequestParam(defaultValue = "") status: String
    ): Any = tryOrErrorResponse(request) {
        val admin = common.getLoggedUser(request) ?: return@tryOrErrorResponse unauthorized(request)
        val message = if (taskService.cancel(id, admin.id)) {
            "The task was cancelled."
        } else {
            "The task was not cancelled, because it is in progress right now or has already ended."
        }
        redirectToList(redirectAttributes, message, kind, status)
    }

    /** Shows the list with the same filter as before the action. */
    private fun redirectToList(redirectAttributes: RedirectAttributes, message: String, kind: String, status: String): String {
        redirectAttributes.addFlashAttribute("infoMessage", message)
        val url = UriComponentsBuilder.fromPath(PATH)
        if (kind.isNotBlank()) url.queryParam("kind", "{kind}")
        if (status.isNotBlank()) url.queryParam("status", "{status}")
        return redirect(url.encode().buildAndExpand(mapOf("kind" to kind, "status" to status)).toUriString())
    }

    companion object {
        const val PATH = "/admin/background-tasks"
        private const val MAX_LIMIT = 200
    }
}
