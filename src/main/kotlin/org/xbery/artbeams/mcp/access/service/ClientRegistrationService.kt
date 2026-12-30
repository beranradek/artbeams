package org.xbery.artbeams.mcp.access.service

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.xbery.artbeams.common.security.RequestLimiter
import org.xbery.artbeams.mcp.access.domain.AgentClient
import org.xbery.artbeams.mcp.access.repository.AgentClientRepository
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.oauth.ClientNames
import org.xbery.artbeams.mcp.oauth.RedirectUriPolicy
import tools.jackson.databind.JsonNode
import java.time.Clock
import java.time.Duration
import java.util.UUID

class ClientRegistrationException(
    message: String,
    val code: String = "invalid_client_metadata",
    val status: HttpStatus = HttpStatus.BAD_REQUEST
) : RuntimeException(message)

/**
 * Registers client applications. Everybody can do it, so the number of registrations is limited and unused clients are deleted.
 * @author Radek Beran
 */
@Service
@ConditionalOnMcp
class ClientRegistrationService(
    private val clientRepository: AgentClientRepository,
    private val redirectUriPolicy: RedirectUriPolicy,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)
    private val limiter = RequestLimiter(MAX_PER_HOUR, Duration.ofHours(1))

    fun register(metadata: JsonNode, ipAddress: String): AgentClient {
        if (!limiter.tryAcquire(ipAddress)) {
            throw ClientRegistrationException("Too many registrations, try it later", "too_many_requests", HttpStatus.TOO_MANY_REQUESTS)
        }
        val redirectUris = metadata
            .path("redirect_uris")
            .values()
            .map { it.asString("") }
            .toSet()
        if (redirectUris.isEmpty() || redirectUris.size > MAX_REDIRECT_URIS || !redirectUris.all(redirectUriPolicy::isAllowed)) {
            throw ClientRegistrationException(
                "Each of redirect_uris must be on localhost or on a host allowed in the settings of this server",
                "invalid_redirect_uri"
            )
        }
        val now = clock.instant()
        clientRepository.deleteUnused(now.minus(UNUSED_CLIENT_VALIDITY))
        if (clientRepository.count() >= MAX_CLIENTS) clientRepository.deleteUnused(now.minus(UNUSED_CLIENT_VALIDITY_WHEN_FULL))
        if (clientRepository.count() >= MAX_CLIENTS) {
            throw ClientRegistrationException("Too many registered clients", "too_many_requests", HttpStatus.TOO_MANY_REQUESTS)
        }
        val client = AgentClient(UUID.randomUUID().toString(), ClientNames.clean(metadata.path("client_name").asString("")), redirectUris, now)
        clientRepository.create(client)
        logger.info("MCP client ${client.id} was registered")
        return client
    }

    private companion object {
        const val MAX_PER_HOUR = 20
        const val MAX_REDIRECT_URIS = 10
        const val MAX_CLIENTS = 1000
        val UNUSED_CLIENT_VALIDITY: Duration = Duration.ofDays(1)
        val UNUSED_CLIENT_VALIDITY_WHEN_FULL: Duration = Duration.ofHours(1)
    }
}
