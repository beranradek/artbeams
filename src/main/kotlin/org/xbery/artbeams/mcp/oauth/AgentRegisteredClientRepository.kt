package org.xbery.artbeams.mcp.oauth

import org.springframework.security.oauth2.core.AuthorizationGrantType
import org.springframework.security.oauth2.core.ClientAuthenticationMethod
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings
import org.springframework.security.oauth2.server.authorization.settings.OAuth2TokenFormat
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings
import org.springframework.stereotype.Component
import org.xbery.artbeams.mcp.access.domain.AgentClient
import org.xbery.artbeams.mcp.access.domain.McpScope
import org.xbery.artbeams.mcp.access.repository.AgentClientRepository
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.config.McpProperties
import java.time.Duration

/**
 * MCP clients for the authorization server of Spring Security. All are public clients with PKCE, there are no client secrets.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class AgentRegisteredClientRepository(
    private val clientRepository: AgentClientRepository,
    private val clientMetadataLoader: ClientMetadataLoader,
    private val properties: McpProperties
) : RegisteredClientRepository {
    override fun save(registeredClient: RegisteredClient): Unit =
        throw UnsupportedOperationException("Clients are registered by ClientRegistrationController")

    override fun findById(id: String): RegisteredClient? = findByClientId(id)

    override fun findByClientId(clientId: String): RegisteredClient? {
        val client = if (clientMetadataLoader.isMetadataUrl(clientId)) {
            clientMetadataLoader.load(clientId)
        } else {
            clientId.takeIf { it.length <= MAX_ID_LENGTH }?.let(clientRepository::findById)
        }
        return client?.let(::toRegisteredClient)
    }

    private fun toRegisteredClient(client: AgentClient): RegisteredClient = RegisteredClient
        .withId(client.id)
        .clientId(client.id)
        .clientName(client.name)
        .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
        .redirectUris { it.addAll(client.redirectUris) }
        .scopes { it.addAll(McpScope.VALUES) }
        .clientSettings(
            ClientSettings
                .builder()
                .requireProofKey(true)
                .requireAuthorizationConsent(true)
                .build()
        ).tokenSettings(
            TokenSettings
                .builder()
                .accessTokenFormat(OAuth2TokenFormat.REFERENCE)
                .authorizationCodeTimeToLive(CODE_VALIDITY)
                .accessTokenTimeToLive(properties.accessTokenValidity)
                .refreshTokenTimeToLive(properties.refreshTokenValidity)
                .reuseRefreshTokens(false)
                .build()
        ).build()

    private companion object {
        const val MAX_ID_LENGTH = 40
        val CODE_VALIDITY: Duration = Duration.ofMinutes(2)
    }
}
