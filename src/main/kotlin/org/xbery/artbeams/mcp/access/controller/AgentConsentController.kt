package org.xbery.artbeams.mcp.access.controller

import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.error.requireFound
import org.xbery.artbeams.mcp.access.domain.McpScope
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.oauth.AgentAuthorizationStore
import org.xbery.artbeams.mcp.oauth.RedirectUriPolicy
import org.xbery.artbeams.mcp.server.AdminPermissions
import org.xbery.artbeams.web.filter.ContentSecurityPolicyHeaderWriter
import org.xbery.artbeams.web.filter.ContentSecurityPolicyServletFilter
import java.net.URI
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse

/**
 * Page where a logged user allows an agent to work in the user's name.
 * @author Radek Beran
 */
@Controller
@ConditionalOnMcp
class AgentConsentController(
    private val authorizationStore: AgentAuthorizationStore,
    private val redirectUriPolicy: RedirectUriPolicy,
    private val adminPermissions: AdminPermissions,
    common: ControllerComponents
) : BaseController(common) {
    // Reason: other data are read from the stored request, a changed URL must not show another application or scopes.
    @GetMapping(PATH)
    fun consent(request: HttpServletRequest, response: HttpServletResponse, @RequestParam state: String): Any = tryOrErrorResponse(request) {
        val authorization = requireFound(
            authorizationStore.findWaitingForConsent(state)?.takeIf { it.principalName == request.userPrincipal?.name }
        ) { "The request of the application is not valid any more. Start the connection in the application again." }
        val redirectUri = requireNotNull(authorization.request.redirectUri)
        val requested = authorization.request.scopes.mapNotNull(McpScope::fromValue)
        val model = createModel(
            request,
            "clientId" to authorization.clientId,
            "clientName" to authorization.clientName,
            "redirectHost" to URI(redirectUri).host,
            "localApplication" to redirectUriPolicy.isLoopback(redirectUri),
            "scopes" to requested.filter { adminPermissions.canUse(it, request.userPrincipal) }.sorted(),
            "state" to state
        )
        response.setHeader(ContentSecurityPolicyHeaderWriter.CSP_HEADER_NAME, contentSecurityPolicy(request, redirectUri))
        ModelAndView("mcp/agentConsent", model)
    }

    // Reason: browsers apply form-action also to the redirect after the form is sent, so the address of the application must be allowed.
    private fun contentSecurityPolicy(request: HttpServletRequest, redirectUri: String): String {
        val uri = URI(redirectUri)
        val origin = "${uri.scheme}://${uri.rawAuthority}"
        val nonce = request.getAttribute(ContentSecurityPolicyServletFilter.CSP_NONCE_ATTRIBUTE)
        return "default-src 'none'; style-src 'self' 'nonce-$nonce'; img-src 'self' data:; form-action 'self' $origin; " +
            "frame-ancestors 'none'; base-uri 'none'"
    }

    companion object {
        const val PATH = "/oauth2/consent"
    }
}
