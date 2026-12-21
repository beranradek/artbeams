package org.xbery.artbeams.emailworkflows.controller

import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowRunInfo
import org.xbery.artbeams.emailworkflows.service.EmailSeriesMessage
import org.xbery.artbeams.emailworkflows.service.EmailWorkflowRunService
import jakarta.servlet.http.HttpServletRequest

/**
 * Public unsubscribe from one e-mail series. GET only shows a confirmation, so link scanners of mail servers
 * cannot unsubscribe the recipient. POST (form button or RFC 8058 one-click from the mailbox provider) unsubscribes.
 */
@Controller
class EmailSeriesUnsubscribeController(
    private val runService: EmailWorkflowRunService,
    common: ControllerComponents
) : BaseController(common) {
    @GetMapping("${EmailSeriesMessage.UNSUBSCRIBE_PATH}/{token}")
    fun showUnsubscribe(request: HttpServletRequest, @PathVariable token: String): ModelAndView =
        page(request, token, runService.findByUnsubscribeToken(token), false)

    @PostMapping("${EmailSeriesMessage.UNSUBSCRIBE_PATH}/{token}")
    fun unsubscribe(request: HttpServletRequest, @PathVariable token: String): ModelAndView =
        page(request, token, runService.unsubscribe(token), true)

    private fun page(request: HttpServletRequest, token: String, run: EmailWorkflowRunInfo?, submitted: Boolean): ModelAndView =
        ModelAndView(
            "emailSeries/unsubscribe",
            createModel(
                request,
                "title" to "Odhlášení ze série e-mailů",
                "found" to (run != null),
                "productTitle" to run?.productTitle.orEmpty(),
                "cancelled" to (run?.cancelled ?: false),
                "submitted" to submitted,
                "actionPath" to EmailSeriesMessage.unsubscribePath(token)
            )
        )
}
