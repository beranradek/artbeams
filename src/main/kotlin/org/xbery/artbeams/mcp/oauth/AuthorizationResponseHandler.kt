package org.xbery.artbeams.mcp.oauth

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.security.core.Authentication
import org.springframework.security.core.AuthenticationException
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.core.OAuth2ErrorCodes
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken
import org.springframework.security.web.authentication.AuthenticationFailureHandler
import org.springframework.security.web.authentication.AuthenticationSuccessHandler
import org.springframework.stereotype.Component
import org.springframework.web.util.UriComponentsBuilder
import org.springframework.web.util.UriUtils
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.activitylog.service.UserActivityLogService
import org.xbery.artbeams.common.http.storedUserAgent
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.config.McpProperties
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse

/**
 * Sends the user back to the agent. Unlike Spring Security, the response names its issuer (RFC 9207), as MCP recommends, so a client
 * that uses more servers cannot send the code to a wrong one.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class AuthorizationResponseHandler(
    private val properties: McpProperties,
    private val clientRepository: AgentRegisteredClientRepository,
    private val activityLogService: UserActivityLogService
) : AuthenticationSuccessHandler,
    AuthenticationFailureHandler {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override fun onAuthenticationSuccess(request: HttpServletRequest, response: HttpServletResponse, authentication: Authentication) {
        val result = authentication as OAuth2AuthorizationCodeRequestAuthenticationToken
        val userId = (result.principal as Authentication).name.substringBefore(":")
        activityLogService.logActivity(
            userId = userId,
            actionType = ActionType.AGENT_ACCESS_GRANTED,
            entityType = EntityType.USER,
            entityId = userId,
            ipAddress = request.remoteAddr,
            userAgent = request.storedUserAgent(),
            details = "client=${clientRepository.findByClientId(result.clientId)?.clientName} scopes=${result.scopes.sorted().joinToString(" ")}"
        )
        redirect(
            response,
            requireNotNull(result.redirectUri),
            OAuth2ParameterNames.CODE to requireNotNull(result.authorizationCode).tokenValue,
            OAuth2ParameterNames.STATE to result.state
        )
    }

    override fun onAuthenticationFailure(request: HttpServletRequest, response: HttpServletResponse, exception: AuthenticationException) {
        val error = (exception as? OAuth2AuthenticationException)?.error
        val failed = (exception as? OAuth2AuthorizationCodeRequestAuthenticationException)?.authorizationCodeRequestAuthentication
        logger.info("Request of an agent for access was refused: ${error?.errorCode} ${error?.description}")
        val redirectUri = failed?.redirectUri
        if (redirectUri.isNullOrBlank()) {
            response.sendError(HttpStatus.BAD_REQUEST.value(), "Invalid request of the application for access")
        } else {
            redirect(
                response,
                redirectUri,
                OAuth2ParameterNames.ERROR to (error?.errorCode ?: OAuth2ErrorCodes.SERVER_ERROR),
                OAuth2ParameterNames.ERROR_DESCRIPTION to error?.description,
                OAuth2ParameterNames.STATE to failed.state
            )
        }
    }

    private fun redirect(response: HttpServletResponse, redirectUri: String, vararg parameters: Pair<String, String?>) {
        val builder = UriComponentsBuilder.fromUriString(redirectUri)
        (parameters.toList() + (ISSUER to properties.issuer)).forEach { (name, value) ->
            if (!value.isNullOrEmpty()) builder.queryParam(name, UriUtils.encode(value, Charsets.UTF_8))
        }
        response.sendRedirect(builder.build(true).toUriString())
    }

    private companion object {
        const val ISSUER = "iss"
    }
}
