package org.xbery.artbeams.mcp.oauth

import org.springframework.http.HttpMethod
import org.springframework.security.authentication.AuthenticationProvider
import org.springframework.security.core.Authentication
import org.springframework.security.crypto.keygen.Base64StringKeyGenerator
import org.springframework.security.oauth2.core.AuthorizationGrantType
import org.springframework.security.oauth2.core.ClientAuthenticationMethod
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.core.OAuth2ErrorCodes
import org.springframework.security.oauth2.core.OAuth2RefreshToken
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenContext
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator
import org.springframework.security.web.authentication.AuthenticationConverter
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import java.time.Clock
import java.util.Base64
import jakarta.servlet.http.HttpServletRequest

/**
 * Refresh tokens for clients without a secret. Spring Security does not issue them by default. The MCP specification allows them
 * when each use replaces the token, which is done here (see `reuseRefreshTokens(false)` and [AgentAuthorizationStore]).
 * @author Radek Beran
 */
internal class RefreshTokenGenerator(
    private val clock: Clock
) : OAuth2TokenGenerator<OAuth2RefreshToken> {
    private val keyGenerator = Base64StringKeyGenerator(Base64.getUrlEncoder().withoutPadding(), TOKEN_BYTES)

    override fun generate(context: OAuth2TokenContext): OAuth2RefreshToken? {
        if (context.tokenType != OAuth2TokenType.REFRESH_TOKEN) return null
        val now = clock.instant()
        // Reason: the id of the access is in the token, so also an old replaced token shows which access was stolen.
        val accessId = requireNotNull(context.authorization) { "A refresh token without an access" }.id
        return OAuth2RefreshToken(
            accessId + ID_SEPARATOR + keyGenerator.generateKey(),
            now,
            now.plus(context.registeredClient.tokenSettings.refreshTokenTimeToLive)
        )
    }

    companion object {
        private const val TOKEN_BYTES = 96
        private const val ID_SEPARATOR = '.'

        /** Id of the access from a refresh token, null when the text has another form. */
        fun accessIdOf(refreshToken: String): String? = refreshToken.substringBefore(ID_SEPARATOR, "").ifEmpty { null }
    }
}

/** Marks a request that a client without a secret authorizes only by a token which it owns: refresh and revocation. */
internal class PublicClientTokenConverter(
    revocationPath: String
) : AuthenticationConverter {
    private val revocation = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, revocationPath)

    override fun convert(request: HttpServletRequest): Authentication? {
        val isRefresh = request.getParameter(OAuth2ParameterNames.GRANT_TYPE) == AuthorizationGrantType.REFRESH_TOKEN.value
        if (!isRefresh && !revocation.matches(request)) return null
        val clientId = request.getParameterValues(OAuth2ParameterNames.CLIENT_ID)?.singleOrNull()?.takeIf { it.isNotBlank() }
            ?: throw OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_REQUEST)
        return OAuth2ClientAuthenticationToken(clientId, ClientAuthenticationMethod.NONE, null, mapOf(OWNS_TOKEN to true))
    }

    companion object {
        const val OWNS_TOKEN = "artbeams.owns_token"
    }
}

/**
 * Accepts the client of a request marked by [PublicClientTokenConverter]. The token itself, and that it belongs to this client,
 * are checked by the providers of Spring Security for refresh and revocation.
 */
internal class PublicClientTokenProvider(
    private val clientRepository: AgentRegisteredClientRepository
) : AuthenticationProvider {
    override fun authenticate(authentication: Authentication): Authentication? {
        val request = authentication as OAuth2ClientAuthenticationToken
        // Reason: a request with an authorization code is checked by the provider of Spring Security, which verifies PKCE.
        if (request.additionalParameters[PublicClientTokenConverter.OWNS_TOKEN] != true) return null
        val client = clientRepository.findOwnerOfToken(request.principal.toString())
            ?: throw OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_CLIENT)
        return OAuth2ClientAuthenticationToken(client, ClientAuthenticationMethod.NONE, null)
    }

    override fun supports(authentication: Class<*>): Boolean = OAuth2ClientAuthenticationToken::class.java.isAssignableFrom(authentication)
}
