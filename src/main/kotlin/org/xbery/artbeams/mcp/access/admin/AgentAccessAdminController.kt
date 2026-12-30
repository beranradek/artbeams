package org.xbery.artbeams.mcp.access.admin

import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.error.requireAuthenticated
import org.xbery.artbeams.mcp.access.service.AgentAccessService
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.config.McpAddress
import org.xbery.artbeams.users.domain.User
import org.xbery.artbeams.users.repository.UserRepository
import jakarta.servlet.http.HttpServletRequest

/**
 * Connected AI agents: overview and end of their access.
 * @author Radek Beran
 */
@Controller
@ConditionalOnMcp
@RequestMapping(AgentAccessAdminController.PATH)
class AgentAccessAdminController(
    private val agentAccessService: AgentAccessService,
    private val userRepository: UserRepository,
    private val address: McpAddress,
    common: ControllerComponents
) : BaseController(common) {
    @GetMapping
    fun list(request: HttpServletRequest): Any = tryOrErrorResponse(request) {
        val agents = agentAccessService.findAgents(requireUser(request))
        val model = createModel(
            request,
            "agents" to agents,
            "logins" to userRepository.findLoginsByIds(agents.map { it.userId }.toSet()),
            "serverUrl" to address.resource,
            "serverProblem" to if (address.isAvailable) "" else McpAddress.PROBLEM
        )
        ModelAndView("admin/agents", model)
    }

    @PostMapping("/{id}/revoke")
    fun revoke(request: HttpServletRequest, @PathVariable id: String): Any = tryOrErrorResponse(request) {
        agentAccessService.revoke(id, requireUser(request))
        redirect(PATH)
    }

    private fun requireUser(request: HttpServletRequest): User =
        requireAuthenticated(requestToOperationCtx(request).loggedUser) { "User is not logged in" }

    companion object {
        const val PATH = "/admin/agents"
    }
}
