package org.xbery.artbeams.mcp.oauth

import org.springframework.security.core.Authentication
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2ErrorCodes
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationContext
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken
import java.util.function.Consumer

/**
 * Checks a request of an agent for access before the user sees the login page: address for the return, scopes and the MCP server
 * for which the tokens will be valid. PKCE is checked by Spring Security.
 * @author Radek Beran
 */
internal class AuthorizationRequestValidator(
    private val redirectUriPolicy: RedirectUriPolicy,
    private val resource: String
) : Consumer<OAuth2AuthorizationCodeRequestAuthenticationContext> {
    override fun accept(context: OAuth2AuthorizationCodeRequestAuthenticationContext) {
        val request = context.getAuthentication<OAuth2AuthorizationCodeRequestAuthenticationToken>()
        val redirectUri = request.redirectUri
        if (redirectUri == null || !redirectUriPolicy.matches(redirectUri, context.registeredClient.redirectUris)) {
            // Reason: nobody is redirected to an address that is not verified.
            throw error(OAuth2ErrorCodes.INVALID_REQUEST, "redirect_uri is missing or not allowed", request, null)
        }
        if (!isForThisServer(request.additionalParameters[RESOURCE], resource)) {
            throw error(INVALID_TARGET, "resource must be $resource", request, redirectUri)
        }
        if (request.scopes.isEmpty() || !context.registeredClient.scopes.containsAll(request.scopes)) {
            throw error(OAuth2ErrorCodes.INVALID_SCOPE, "OAuth 2.0 Parameter: ${OAuth2ParameterNames.SCOPE}", request, redirectUri)
        }
    }

    private fun error(
        code: String,
        description: String,
        request: OAuth2AuthorizationCodeRequestAuthenticationToken,
        redirectUri: String?
    ) = OAuth2AuthorizationCodeRequestAuthenticationException(
        OAuth2Error(code, description, null),
        OAuth2AuthorizationCodeRequestAuthenticationToken(
            request.authorizationUri,
            request.clientId,
            request.principal as Authentication,
            redirectUri,
            request.state,
            request.scopes,
            request.additionalParameters
        )
    )

    companion object {
        /** Parameter with the address of the MCP server (RFC 8707). */
        const val RESOURCE = "resource"
        const val INVALID_TARGET = "invalid_target"

        /** Older clients do not send the parameter. Their tokens are also valid only for this server. */
        fun isForThisServer(requested: Any?, resource: String): Boolean = when (requested) {
            null -> true
            is String -> requested.trimEnd('/') == resource
            is Array<*> -> requested.all { it is String && it.trimEnd('/') == resource }
            else -> false
        }
    }
}
