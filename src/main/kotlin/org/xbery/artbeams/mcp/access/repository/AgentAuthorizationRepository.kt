package org.xbery.artbeams.mcp.access.repository

import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.xbery.artbeams.jooq.schema.tables.records.AgentAuthorizationsRecord
import org.xbery.artbeams.jooq.schema.tables.references.AGENT_AUTHORIZATIONS
import org.xbery.artbeams.mcp.access.domain.AgentAuthorization
import org.xbery.artbeams.mcp.access.domain.AgentAuthorizationRequest
import org.xbery.artbeams.mcp.server.McpJson
import tools.jackson.databind.JsonNode
import java.time.Instant

/**
 * Access of agents in the name of users.
 * @author Radek Beran
 */
@Repository
class AgentAuthorizationRepository(
    private val dsl: DSLContext
) {
    fun findById(id: String): AgentAuthorization? = findOne(AGENT_AUTHORIZATIONS.ID.eq(id))

    fun findByStateHash(hash: String): AgentAuthorization? = findOne(AGENT_AUTHORIZATIONS.STATE_HASH.eq(hash))

    fun findByCodeHash(hash: String): AgentAuthorization? = findOne(AGENT_AUTHORIZATIONS.CODE_HASH.eq(hash))

    fun findByAccessTokenHash(hash: String): AgentAuthorization? = findOne(AGENT_AUTHORIZATIONS.ACCESS_TOKEN_HASH.eq(hash))

    fun findByRefreshTokenHash(hash: String): AgentAuthorization? = findOne(AGENT_AUTHORIZATIONS.REFRESH_TOKEN_HASH.eq(hash))

    fun findByPreviousRefreshTokenHash(hash: String): AgentAuthorization? = dsl
        .selectFrom(AGENT_AUTHORIZATIONS)
        .where(AGENT_AUTHORIZATIONS.PREVIOUS_REFRESH_TOKEN_HASH.eq(hash))
        .limit(1)
        .fetchOne(::toEntity)

    /** Agents with valid tokens. @param userId null for agents of all users */
    fun findActive(userId: String?, now: Instant): List<AgentAuthorization> = dsl
        .selectFrom(AGENT_AUTHORIZATIONS)
        .where(AGENT_AUTHORIZATIONS.EXPIRES.gt(now))
        .and(AGENT_AUTHORIZATIONS.ACCESS_TOKEN_HASH.isNotNull)
        .and(userId?.let { AGENT_AUTHORIZATIONS.USER_ID.eq(it) } ?: DSL.noCondition())
        .orderBy(AGENT_AUTHORIZATIONS.CREATED.desc())
        .fetch(::toEntity)

    fun create(authorization: AgentAuthorization) {
        dsl.insertInto(AGENT_AUTHORIZATIONS).set(toRecord(authorization)).execute()
    }

    /**
     * Stores the authorization as its next version.
     * @return false when it was changed or deleted since it was read
     */
    fun update(authorization: AgentAuthorization): Boolean = dsl
        .update(AGENT_AUTHORIZATIONS)
        .set(toRecord(authorization.copy(version = authorization.version + 1)))
        .where(AGENT_AUTHORIZATIONS.ID.eq(authorization.id))
        .and(AGENT_AUTHORIZATIONS.VERSION.eq(authorization.version))
        .execute() == 1

    fun delete(id: String): Boolean = dsl.deleteFrom(AGENT_AUTHORIZATIONS).where(AGENT_AUTHORIZATIONS.ID.eq(id)).execute() == 1

    fun deleteByUser(userId: String): Int = dsl.deleteFrom(AGENT_AUTHORIZATIONS).where(AGENT_AUTHORIZATIONS.USER_ID.eq(userId)).execute()

    fun deleteExpired(now: Instant): Int = dsl.deleteFrom(AGENT_AUTHORIZATIONS).where(AGENT_AUTHORIZATIONS.EXPIRES.le(now)).execute()

    private fun findOne(condition: Condition): AgentAuthorization? =
        dsl.selectFrom(AGENT_AUTHORIZATIONS).where(condition).fetchOne(::toEntity)

    private fun toEntity(rec: AgentAuthorizationsRecord) = AgentAuthorization(
        id = requireNotNull(rec.id),
        version = requireNotNull(rec.version),
        userId = requireNotNull(rec.userId),
        principalName = requireNotNull(rec.principalName),
        clientId = requireNotNull(rec.clientId),
        clientName = requireNotNull(rec.clientName),
        resource = requireNotNull(rec.resource),
        scopes = requireNotNull(rec.scopes).split(' ').filter { it.isNotEmpty() }.toSet(),
        request = toRequest(McpJson.read(requireNotNull(rec.authorizationRequest))),
        stateHash = rec.stateHash,
        codeHash = rec.codeHash,
        codeExpires = rec.codeExpires,
        codeUsed = rec.codeUsed == true,
        accessTokenHash = rec.accessTokenHash,
        accessTokenExpires = rec.accessTokenExpires,
        refreshTokenHash = rec.refreshTokenHash,
        refreshTokenExpires = rec.refreshTokenExpires,
        previousRefreshTokenHash = rec.previousRefreshTokenHash,
        created = requireNotNull(rec.created),
        modified = requireNotNull(rec.modified),
        expires = requireNotNull(rec.expires)
    )

    private fun toRecord(entity: AgentAuthorization) = AgentAuthorizationsRecord(
        id = entity.id,
        version = entity.version,
        userId = entity.userId,
        principalName = entity.principalName,
        clientId = entity.clientId,
        clientName = entity.clientName,
        resource = entity.resource,
        scopes = entity.scopes.sorted().joinToString(" "),
        authorizationRequest = McpJson.write(toJson(entity.request)),
        stateHash = entity.stateHash,
        codeHash = entity.codeHash,
        codeExpires = entity.codeExpires,
        codeUsed = entity.codeUsed,
        accessTokenHash = entity.accessTokenHash,
        accessTokenExpires = entity.accessTokenExpires,
        refreshTokenHash = entity.refreshTokenHash,
        refreshTokenExpires = entity.refreshTokenExpires,
        previousRefreshTokenHash = entity.previousRefreshTokenHash,
        created = entity.created,
        modified = entity.modified,
        expires = entity.expires
    ).also { record -> record.touched(true) }

    private fun toJson(request: AgentAuthorizationRequest): Map<String, Any?> = mapOf(
        "authorizationUri" to request.authorizationUri,
        "redirectUri" to request.redirectUri,
        "scopes" to request.scopes.toList(),
        "state" to request.state,
        "codeChallenge" to request.codeChallenge,
        "codeChallengeMethod" to request.codeChallengeMethod
    )

    private fun toRequest(json: JsonNode) = AgentAuthorizationRequest(
        authorizationUri = json.path("authorizationUri").stringValue(),
        redirectUri = json.path("redirectUri").stringValue(null),
        scopes = json
            .path("scopes")
            .values()
            .map { it.stringValue() }
            .toSet(),
        state = json.path("state").stringValue(null),
        codeChallenge = json.path("codeChallenge").stringValue(null),
        codeChallengeMethod = json.path("codeChallengeMethod").stringValue(null)
    )
}
