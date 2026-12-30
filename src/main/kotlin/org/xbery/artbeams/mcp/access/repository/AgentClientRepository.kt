package org.xbery.artbeams.mcp.access.repository

import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import org.xbery.artbeams.jooq.schema.tables.records.AgentClientsRecord
import org.xbery.artbeams.jooq.schema.tables.references.AGENT_AUTHORIZATIONS
import org.xbery.artbeams.jooq.schema.tables.references.AGENT_CLIENTS
import org.xbery.artbeams.mcp.access.domain.AgentClient
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import java.time.Instant

/**
 * Client applications that registered themselves.
 * @author Radek Beran
 */
@Repository
@ConditionalOnMcp
class AgentClientRepository(
    private val dsl: DSLContext
) {
    fun findById(id: String): AgentClient? = dsl
        .selectFrom(AGENT_CLIENTS)
        .where(AGENT_CLIENTS.ID.eq(id))
        .fetchOne { rec ->
            AgentClient(
                id = requireNotNull(rec.id),
                name = requireNotNull(rec.clientName),
                redirectUris = requireNotNull(rec.redirectUris).lines().toSet(),
                created = requireNotNull(rec.created)
            )
        }

    fun count(): Int = dsl.fetchCount(AGENT_CLIENTS)

    fun create(client: AgentClient) {
        dsl
            .insertInto(AGENT_CLIENTS)
            .set(AgentClientsRecord(client.id, client.name, client.redirectUris.joinToString("\n"), client.created))
            .execute()
    }

    /** Deletes clients registered before the given time to which no user allows access. */
    fun deleteUnused(registeredBefore: Instant): Int = dsl
        .deleteFrom(AGENT_CLIENTS)
        .where(AGENT_CLIENTS.CREATED.lt(registeredBefore))
        .andNotExists(dsl.selectOne().from(AGENT_AUTHORIZATIONS).where(AGENT_AUTHORIZATIONS.CLIENT_ID.eq(AGENT_CLIENTS.ID)))
        .execute()
}
