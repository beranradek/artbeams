package org.xbery.artbeams.mcp.oauth

import org.springframework.security.core.GrantedAuthority
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.oauth2.core.OAuth2AuthenticatedPrincipal
import org.springframework.security.oauth2.core.OAuth2TokenIntrospectionClaimNames
import org.springframework.security.oauth2.server.resource.introspection.BadOpaqueTokenException
import org.springframework.security.oauth2.server.resource.introspection.OpaqueTokenIntrospector
import org.springframework.stereotype.Component
import org.xbery.artbeams.mcp.access.domain.AgentAuthorization
import org.xbery.artbeams.mcp.access.domain.McpScope
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.users.domain.CommonRoles
import org.xbery.artbeams.users.domain.User
import org.xbery.artbeams.users.repository.UserRepository

/** Agent that calls the MCP server, with the user in whose name it works. The user and roles are current, not from the time of the login. */
class AgentPrincipal(
    val user: User,
    val scopes: Set<McpScope>,
    val clientName: String,
    private val claims: Map<String, Any>,
    val accessId: String = ""
) : OAuth2AuthenticatedPrincipal {
    override fun getName(): String = user.id

    override fun getAttributes(): Map<String, Any> = claims

    override fun getAuthorities(): Collection<GrantedAuthority> = scopes.map { SimpleGrantedAuthority("SCOPE_${it.value}") }
}

/**
 * Finds the user for an access token. It is done for each request, so a revoked access or a removed role has effect at once.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class AgentTokenIntrospector(
    private val authorizationStore: AgentAuthorizationStore,
    private val userRepository: UserRepository
) : OpaqueTokenIntrospector {
    override fun introspect(token: String): OAuth2AuthenticatedPrincipal {
        val authorization = authorizationStore.findByValidAccessToken(token) ?: throw BadOpaqueTokenException("The access token is not valid")
        return toAgent(authorization) ?: throw BadOpaqueTokenException("The user has no access to the administration")
    }

    /** Agent for an access that is still valid, with the current roles of the user. */
    fun findAgent(accessId: String): AgentPrincipal? = authorizationStore.findActive(accessId)?.let(::toAgent)

    private fun toAgent(authorization: AgentAuthorization): AgentPrincipal? {
        val user = userRepository.findByIdWithRoles(authorization.userId)?.takeIf { it.roleNames.any(EDITOR_ROLES::contains) } ?: return null
        val expires = requireNotNull(authorization.accessTokenExpires)
        return AgentPrincipal(
            user = user,
            scopes = authorization.scopes.mapNotNull(McpScope::fromValue).toSet(),
            clientName = authorization.clientName,
            claims = mapOf(
                OAuth2TokenIntrospectionClaimNames.IAT to minOf(authorization.modified, expires.minusSeconds(1)),
                OAuth2TokenIntrospectionClaimNames.EXP to expires
            ),
            accessId = authorization.id
        )
    }

    companion object {
        /** Roles that can enter the administration of articles. What each of them can do is decided for each tool. */
        val EDITOR_ROLES = setOf(CommonRoles.ADMIN.roleName, CommonRoles.REDACTOR.roleName)
    }
}
