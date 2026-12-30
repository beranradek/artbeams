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
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenContext
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator
import org.springframework.security.web.authentication.AuthenticationConverter
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import java.security.MessageDigest
import java.time.Clock
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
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
        val access = requireNotNull(context.authorization) { "A refresh token without an access" }
        val code = requireNotNull(access.getToken(OAuth2AuthorizationCode::class.java)) { "A refresh token without a code" }
        val value = access.id + SEPARATOR + keyGenerator.generateKey()
        return OAuth2RefreshToken(
            value + SEPARATOR + signature(value, TokenHashes.hashOf(code.token.tokenValue)),
            now,
            now.plus(context.registeredClient.tokenSettings.refreshTokenTimeToLive)
        )
    }

    companion object {
        private const val TOKEN_BYTES = 96
        private const val SEPARATOR = '.'
        private const val SIGNATURE_ALGORITHM = "HmacSHA256"

        /** Id of the access from a refresh token, null when the text has another form. */
        fun accessIdOf(refreshToken: String): String? = refreshToken.substringBefore(SEPARATOR, "").ifEmpty { null }

        /**
         * Whether the token was really issued for the access, now or any time before. The id alone is not a secret.
         * @param codeHash hash of the authorization code with which the access started
         */
        fun isIssuedFor(refreshToken: String, codeHash: String): Boolean {
            val expected = signature(refreshToken.substringBeforeLast(SEPARATOR, ""), codeHash)
            return MessageDigest.isEqual(expected.toByteArray(), refreshToken.substringAfterLast(SEPARATOR).toByteArray())
        }

        // Reason: the hash of the random code stays with the access all the time and is never sent anywhere, so it can be the key.
        // Who knows the code can end the access anyway, by its second use.
        private fun signature(value: String, codeHash: String): String {
            val mac = Mac.getInstance(SIGNATURE_ALGORITHM).apply { init(SecretKeySpec(codeHash.toByteArray(), SIGNATURE_ALGORITHM)) }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(value.toByteArray()))
        }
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
