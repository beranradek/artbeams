package org.xbery.artbeams.search.repository

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.mockk
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import org.jooq.tools.jdbc.MockConnection
import org.jooq.tools.jdbc.MockDataProvider
import org.jooq.tools.jdbc.MockResult
import org.xbery.artbeams.common.json.ObjectMappers

/**
 * @author Radek Beran
 */
class SearchIndexRepositoryTest :
    StringSpec({
        "query and characters are normalized regardless of case and diacritics" {
            SearchNormalization.normalize("  Příliš ŽLUŤOUČKÝ kůň úpěl ďábelské ÓDY ") shouldBe "prilis zlutoucky kun upel dabelske ody"
            SearchNormalization.normalize("spanek 100% ok") shouldBe "spanek 100% ok"
        }

        "search and suggestions compare the normalized query with normalized columns" {
            listOf<(SearchIndexRepository) -> Unit>({ it.searchWithPrefix("Spánek") }, { it.getSuggestions("Spánek") }).forEach { find ->
                val statements = mutableListOf<Pair<String, List<Any?>>>()
                val provider = MockDataProvider { context ->
                    statements += context.sql() to context.bindings().toList()
                    arrayOf(MockResult(0, DSL.using(SQLDialect.POSTGRES).newResult()))
                }

                find(SearchIndexRepository(DSL.using(MockConnection(provider), SQLDialect.POSTGRES), mockk(), mockk(), MAPPER))

                val (sql, bindings) = statements.single()
                sql shouldContain "lower(translate("
                bindings shouldContain "spanek"
            }
        }
    }) {
    companion object {
        private val MAPPER = ObjectMappers.DEFAULT_MAPPER
    }
}
