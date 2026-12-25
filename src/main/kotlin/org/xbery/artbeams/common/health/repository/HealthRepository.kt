package org.xbery.artbeams.common.health.repository

import org.jooq.DSLContext
import org.springframework.stereotype.Repository

/**
 * The cheapest possible query, only checks that the database answers.
 * @author Radek Beran
 */
@Repository
class HealthRepository(
    private val dsl: DSLContext
) {
    /** @throws RuntimeException when the database does not answer */
    fun pingDatabase() {
        dsl.selectOne().queryTimeout(QUERY_TIMEOUT_SECONDS).fetch()
    }

    companion object {
        private const val QUERY_TIMEOUT_SECONDS = 2
    }
}
