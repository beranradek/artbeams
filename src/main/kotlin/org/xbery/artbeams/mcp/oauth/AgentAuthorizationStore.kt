package org.xbery.artbeams.mcp.oauth

import org.slf4j.LoggerFactory
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.oauth2.core.AuthorizationGrantType
import org.springframework.security.oauth2.core.OAuth2AccessToken
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.core.OAuth2ErrorCodes
import org.springframework.security.oauth2.core.OAuth2RefreshToken
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames
import org.springframework.security.oauth2.core.endpoint.PkceParameterNames
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient
import org.springframework.stereotype.Component
import org.xbery.artbeams.mcp.access.domain.AgentAuthorization
import org.xbery.artbeams.mcp.access.domain.AgentAuthorizationRequest
import org.xbery.artbeams.mcp.access.repository.AgentAuthorizationRepository
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.config.McpAddress
import org.xbery.artbeams.mcp.config.McpProperties
import java.security.Principal
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * Storage of the authorization server of Spring Security. The implementation of Spring stores tokens as readable text and
 * the serialized logged user, which can contain the hash of the password. This one stores hashes of tokens and the id of the user.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class AgentAuthorizationStore(
    private val authorizationRepository: AgentAuthorizationRepository,
    private val clientRepository: AgentRegisteredClientRepository,
    private val properties: McpProperties,
    private val address: McpAddress,
    private val clock: Clock
) : OAuth2AuthorizationService {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override fun save(authorization: OAuth2Authorization) {
        val stored = authorization.getAttribute<AgentAuthorization>(STORED)
        if (stored == null) {
            authorizationRepository.deleteExpired(clock.instant())
            authorizationRepository.create(toNewEntity(authorization))
        } else if (authorization.refreshToken?.isInvalidated == true) {
            authorizationRepository.delete(stored.id)
        } else if (!authorizationRepository.update(updated(stored, authorization))) {
            // Reason: two requests used the same code or refresh token at once. One of them can be an attacker, so nobody keeps the access.
            authorizationRepository.delete(stored.id)
            logger.warn("Access of agent ${stored.id} of user ${stored.userId} was revoked: concurrent use of the same code or token")
            throw OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT)
        }
    }

    override fun remove(authorization: OAuth2Authorization) {
        authorizationRepository.delete(authorization.id)
    }

    override fun findById(id: String): OAuth2Authorization? = authorizationRepository.findById(id)?.let { toAuthorization(it, null) }

    override fun findByToken(token: String, tokenType: OAuth2TokenType?): OAuth2Authorization? {
        val hash = TokenHashes.hash(token)
        val found = when (tokenType?.value) {
            OAuth2ParameterNames.STATE -> authorizationRepository.findByStateHash(hash)
            OAuth2ParameterNames.CODE -> authorizationRepository.findByCodeHash(hash)
            OAuth2TokenType.ACCESS_TOKEN.value -> authorizationRepository.findByAccessTokenHash(hash)
            OAuth2TokenType.REFRESH_TOKEN.value -> authorizationRepository.findByRefreshTokenHash(hash) ?: rejectReplacedToken(token, hash)
            null -> authorizationRepository.findByAccessTokenHash(hash) ?: authorizationRepository.findByRefreshTokenHash(hash)
            else -> null
        }
        return found?.takeIf { it.expires.isAfter(clock.instant()) }?.let { toAuthorization(it, token) }
    }

    /** Request that waits for the consent of the user. */
    fun findWaitingForConsent(state: String): AgentAuthorization? =
        authorizationRepository.findByStateHash(TokenHashes.hash(state))?.takeIf { it.expires.isAfter(clock.instant()) }

    /** Access that the user or an administrator did not end. */
    fun findActive(id: String): AgentAuthorization? = authorizationRepository
        .findById(id)
        ?.takeIf { it.active && it.expires.isAfter(clock.instant()) && it.resource == address.resource }

    /** Access for a valid access token issued for this MCP server. */
    fun findByValidAccessToken(token: String): AgentAuthorization? = authorizationRepository
        .findByAccessTokenHash(TokenHashes.hash(token))
        ?.takeIf {
            it.accessTokenExpires?.isAfter(clock.instant()) == true && it.expires.isAfter(clock.instant()) &&
                it.resource == address.resource
        }

    private fun rejectReplacedToken(token: String, hash: String): AgentAuthorization? {
        val authorization = RefreshTokenGenerator.accessIdOf(token)?.let(authorizationRepository::findById) ?: return null
        // Reason: the id of the access is not a secret, a made-up token with it must not end the access. The previous token is compared
        // also by its hash, because tokens issued by older versions of the application have no signature.
        val wasIssued = authorization.previousRefreshTokenHash == hash ||
            authorization.codeHash?.let { RefreshTokenGenerator.isIssuedFor(token, it) } == true
        if (!wasIssued) return null
        // Reason: a client that did not get the response repeats the request soon. Later use means that the token was copied.
        val isRepeatedRequest = authorization.previousRefreshTokenHash == hash &&
            !authorization.modified.plus(REPEATED_REQUEST_TOLERANCE).isBefore(clock.instant())
        if (!isRepeatedRequest) {
            authorizationRepository.delete(authorization.id)
            logger.warn("Access of agent ${authorization.id} of user ${authorization.userId} was revoked: use of a replaced refresh token")
        }
        return null
    }

    private fun toNewEntity(authorization: OAuth2Authorization): AgentAuthorization {
        val now = clock.instant()
        val request = requireNotNull(authorization.getAttribute<OAuth2AuthorizationRequest>(OAuth2AuthorizationRequest::class.java.name))
        val client = requireNotNull(clientRepository.findById(authorization.registeredClientId))
        return updated(
            AgentAuthorization(
                id = authorization.id,
                version = 0,
                userId = authorization.principalName.substringBefore(PRINCIPAL_SEPARATOR),
                principalName = authorization.principalName,
                clientId = client.clientId,
                clientName = client.clientName,
                resource = address.resource,
                scopes = emptySet(),
                request = AgentAuthorizationRequest(
                    authorizationUri = request.authorizationUri,
                    redirectUri = request.redirectUri,
                    scopes = request.scopes,
                    state = request.state,
                    codeChallenge = request.additionalParameters[PkceParameterNames.CODE_CHALLENGE] as? String,
                    codeChallengeMethod = request.additionalParameters[PkceParameterNames.CODE_CHALLENGE_METHOD] as? String
                ),
                created = now,
                modified = now,
                expires = now
            ),
            authorization
        )
    }

    private fun updated(stored: AgentAuthorization, authorization: OAuth2Authorization): AgentAuthorization {
        val now = clock.instant()
        val code = authorization.getToken(OAuth2AuthorizationCode::class.java)
        val access = authorization.accessToken
        val refresh = authorization.refreshToken
        val refreshHash = refresh?.token?.let { TokenHashes.hashOf(it.tokenValue) }
        val state = authorization.getAttribute<String>(OAuth2ParameterNames.STATE)
        return stored.copy(
            scopes = authorization.authorizedScopes.orEmpty(),
            stateHash = state?.let(TokenHashes::hashOf),
            codeHash = code?.token?.let { TokenHashes.hashOf(it.tokenValue) },
            codeExpires = code?.token?.expiresAt,
            codeUsed = code?.isInvalidated == true,
            accessTokenHash = access?.takeUnless { it.isInvalidated }?.token?.let { TokenHashes.hashOf(it.tokenValue) },
            accessTokenExpires = access?.token?.expiresAt,
            refreshTokenHash = refreshHash,
            refreshTokenExpires = refresh?.token?.expiresAt,
            previousRefreshTokenHash = stored.refreshTokenHash?.takeIf { it != refreshHash } ?: stored.previousRefreshTokenHash,
            modified = now,
            // Reason: also an access that is renewed all the time ends, the user then allows it again.
            expires = minOf(
                refresh?.token?.expiresAt ?: access?.token?.expiresAt ?: now.plus(CONSENT_VALIDITY),
                stored.created.plus(properties.maxAccessValidity)
            )
        )
    }

    /** @param token value with which the record was found, other values are not known */
    private fun toAuthorization(entity: AgentAuthorization, token: String?): OAuth2Authorization {
        val client = clientRepository.stored(entity.clientId, entity.clientName, entity.request.redirectUri)
        val tokenHash = token?.let(TokenHashes::hash)

        fun valueOf(hash: String): String = if (hash == tokenHash) requireNotNull(token) else TokenHashes.placeholder(hash)
        val builder = OAuth2Authorization
            .withRegisteredClient(client)
            .id(entity.id)
            .principalName(entity.principalName)
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .authorizedScopes(entity.scopes)
            .attribute(STORED, entity)
            .attribute(OAuth2AuthorizationRequest::class.java.name, toRequest(entity, client))
            // Reason: roles are not needed here, they are read from the database for each call of a tool.
            .attribute(Principal::class.java.name, UsernamePasswordAuthenticationToken.authenticated(entity.principalName, null, emptyList()))
        entity.stateHash?.let { builder.attribute(OAuth2ParameterNames.STATE, valueOf(it)) }
        entity.codeHash?.let { hash ->
            val expires = requireNotNull(entity.codeExpires)
            builder.token(OAuth2AuthorizationCode(valueOf(hash), beforeExpiration(expires), expires), invalidated(entity.codeUsed))
        }
        entity.accessTokenExpires?.let { expires ->
            val value = entity.accessTokenHash?.let(::valueOf) ?: TokenHashes.placeholder("")
            val accessToken = OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER,
                value,
                beforeExpiration(expires),
                expires,
                entity.scopes
            )
            builder.token(accessToken, invalidated(entity.accessTokenHash == null))
        }
        entity.refreshTokenHash?.let { hash ->
            val expires = requireNotNull(entity.refreshTokenExpires)
            builder.token(OAuth2RefreshToken(valueOf(hash), beforeExpiration(expires), expires), invalidated(false))
        }
        return builder.build()
    }

    private fun toRequest(entity: AgentAuthorization, client: RegisteredClient): OAuth2AuthorizationRequest = OAuth2AuthorizationRequest
        .authorizationCode()
        .authorizationUri(entity.request.authorizationUri)
        .clientId(client.clientId)
        .redirectUri(entity.request.redirectUri)
        .scopes(entity.request.scopes)
        .state(entity.request.state)
        .additionalParameters(
            listOfNotNull(
                entity.request.codeChallenge?.let { PkceParameterNames.CODE_CHALLENGE to it },
                entity.request.codeChallengeMethod?.let { PkceParameterNames.CODE_CHALLENGE_METHOD to it }
            ).toMap()
        ).build()

    // Reason: the time of issue is not stored, Spring only requires that it is before the expiration.
    private fun beforeExpiration(expires: Instant): Instant = expires.minusSeconds(1)

    private fun invalidated(value: Boolean): (MutableMap<String, Any>) -> Unit =
        { it[OAuth2Authorization.Token.INVALIDATED_METADATA_NAME] = value }

    private companion object {
        /** Attribute with the stored record. It is not saved. */
        const val STORED = "artbeams.stored"
        const val PRINCIPAL_SEPARATOR = ":"
        val CONSENT_VALIDITY: Duration = Duration.ofMinutes(10)
        val REPEATED_REQUEST_TOLERANCE: Duration = Duration.ofSeconds(30)
    }
}
