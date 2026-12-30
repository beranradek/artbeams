package org.xbery.artbeams.mcp.access.domain

import java.time.Instant

/**
 * Access of an agent in the name of a user. Codes and tokens are only SHA-256 hashes, the values know only the agent.
 * @author Radek Beran
 */
data class AgentAuthorization(
    val id: String,
    /** Number of the change. A concurrent use of the same code or token is recognised by it. */
    val version: Int,
    val userId: String,
    /** Name of the logged user in Spring Security. */
    val principalName: String,
    val clientId: String,
    val clientName: String,
    /** Address of the MCP server for which the tokens are valid. */
    val resource: String,
    /** Scopes allowed by the user, empty before the consent. */
    val scopes: Set<String>,
    val request: AgentAuthorizationRequest,
    val stateHash: String? = null,
    val codeHash: String? = null,
    val codeExpires: Instant? = null,
    val codeUsed: Boolean = false,
    val accessTokenHash: String? = null,
    val accessTokenExpires: Instant? = null,
    val refreshTokenHash: String? = null,
    val refreshTokenExpires: Instant? = null,
    /** Replaced refresh token. Its use means that somebody copied it. */
    val previousRefreshTokenHash: String? = null,
    val created: Instant,
    val modified: Instant,
    /** Time when nothing in this record is valid any more. */
    val expires: Instant
) {
    /** Whether the user allowed the access and the agent got its tokens. */
    val active: Boolean get() = refreshTokenHash != null || accessTokenHash != null
}

/** Request of the agent for access. The values are needed until the tokens are issued. */
data class AgentAuthorizationRequest(
    val authorizationUri: String,
    val redirectUri: String?,
    val scopes: Set<String>,
    val state: String?,
    val codeChallenge: String?,
    val codeChallengeMethod: String?
)

/** Client application that registered itself. */
data class AgentClient(
    val id: String,
    val name: String,
    val redirectUris: Set<String>,
    val created: Instant
)
