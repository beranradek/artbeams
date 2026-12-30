package org.xbery.artbeams.consents.repository

import org.jooq.DSLContext
import org.jooq.Field
import org.jooq.Table
import org.jooq.impl.DSL.field
import org.jooq.impl.DSL.value
import org.springframework.stereotype.Repository
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.overview.ResultPage
import org.xbery.artbeams.common.repository.AbstractMappingRepository
import org.xbery.artbeams.consents.domain.Consent
import org.xbery.artbeams.consents.domain.ConsentType
import org.xbery.artbeams.consents.repository.mapper.ConsentMapper
import org.xbery.artbeams.consents.repository.mapper.ConsentUnmapper
import org.xbery.artbeams.jooq.schema.tables.records.ConsentsRecord
import org.xbery.artbeams.jooq.schema.tables.references.CONSENTS
import java.time.Instant

/**
 * Repository for consent records.
 * @author Radek Beran
 */
@Repository
class ConsentRepository(
    override val dsl: DSLContext,
    override val mapper: ConsentMapper,
    override val unmapper: ConsentUnmapper
) : AbstractMappingRepository<Consent, ConsentsRecord>(
        dsl,
        mapper,
        unmapper
    ) {
    override val table: Table<ConsentsRecord> = CONSENTS
    override val idField: Field<String?> = CONSENTS.ID

    /**
     * Finds all consents with pagination.
     */
    fun findAllConsents(pagination: Pagination): ResultPage<Consent> =
        findByCriteria(
            null,
            CONSENTS.VALID_FROM.desc(),
            pagination,
            mapper
        )

    /**
     * Finds all consents for a given login (email).
     */
    fun findByLogin(login: String): List<Consent> = dsl
        .selectFrom(table)
        .where(CONSENTS.LOGIN.eq(login))
        .orderBy(CONSENTS.VALID_FROM.desc())
        .fetch(mapper)

    /**
     * Finds all consents for a given login and consent type.
     */
    fun findByLoginAndType(login: String, consentType: ConsentType): List<Consent> = dsl
        .selectFrom(table)
        .where(CONSENTS.LOGIN.eq(login))
        .and(CONSENTS.CONSENT_TYPE.eq(consentType.name))
        .orderBy(CONSENTS.VALID_FROM.desc())
        .fetch(mapper)

    /**
     * Finds currently valid consents for a given login and consent type.
     */
    fun findValidConsents(login: String, consentType: ConsentType, timestamp: Instant): List<Consent> = dsl
        .selectFrom(table)
        .where(CONSENTS.LOGIN.eq(login))
        .and(CONSENTS.CONSENT_TYPE.eq(consentType.name))
        .and(CONSENTS.VALID_FROM.le(timestamp))
        .and(CONSENTS.VALID_TO.gt(timestamp))
        .orderBy(CONSENTS.VALID_FROM.desc())
        .fetch(mapper)

    /**
     * Other calls for the same login wait until the end of the current transaction.
     */
    fun lockLogin(login: String) {
        dsl.select(field("pg_advisory_xact_lock(hashtext({0}))", value("consents:$login"))).execute()
    }

    /**
     * Replaces login (email) in all consents of the given login, e.g. to pseudonymize history of consents
     * that is kept as a proof of consent.
     * @return number of updated records
     */
    fun replaceLogin(login: String, newLogin: String): Int = dsl
        .update(table)
        .set(CONSENTS.LOGIN, newLogin)
        .where(CONSENTS.LOGIN.eq(login))
        .execute()

    /**
     * Updates valid_to timestamp to revoke a consent.
     */
    fun revoke(id: String, validTo: Instant): Int = dsl
        .update(table)
        .set(CONSENTS.VALID_TO, validTo)
        .where(CONSENTS.ID.eq(id))
        .execute()
}
