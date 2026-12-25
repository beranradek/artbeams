package org.xbery.artbeams.search.repository

import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import org.testcontainers.postgresql.PostgreSQLContainer
import org.xbery.artbeams.common.json.ObjectMappers
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.search.domain.EntityType
import org.xbery.artbeams.search.domain.SearchIndexEntry
import org.xbery.artbeams.search.repository.mapper.SearchIndexMapper
import org.xbery.artbeams.search.repository.mapper.SearchIndexUnmapper
import java.io.File
import java.time.Instant

/**
 * Search queries against a throwaway PostgreSQL in Docker with the real schema.
 * @author Radek Beran
 */
@EnabledIf(DockerCondition::class)
class SearchIndexRepositoryTest :
    StringSpec({
        val postgres = PostgreSQLContainer("postgres:17")
        lateinit var dsl: DSLContext
        lateinit var repository: SearchIndexRepository

        beforeSpec {
            postgres.start()
            postgres.createConnection("").use { it.createStatement().execute(File("src/main/resources/sql/create_tables.sql").readText()) }
            dsl = DSL.using(postgres.createConnection(""), SQLDialect.POSTGRES)
            val mapper = ObjectMappers.DEFAULT_MAPPER
            repository = SearchIndexRepository(dsl, SearchIndexMapper(mapper), SearchIndexUnmapper(mapper), mapper)
        }
        afterSpec { postgres.stop() }
        beforeTest { repository.deleteAll() }

        fun index(
            title: String,
            description: String? = null,
            keywords: String? = null,
            type: EntityType = EntityType.ARTICLE,
            validFrom: Instant? = PUBLISHED
        ) {
            repository.create(
                SearchIndexEntry.Empty.copy(
                    id = title.hashCode().toString(),
                    entityType = type,
                    title = title,
                    description = description,
                    keywords = keywords,
                    slug = "slug",
                    validFrom = validFrom
                )
            )
        }

        fun search(query: String) = repository.search(query).map { it.title }

        "finds all forms of a Czech word from any of them, also without diacritics" {
            index("Odpočinek a nabírání energie při migréně")
            index("Spánkové improvizace")
            index("Záchrana spánku na dovolené")
            index("Spánek", type = EntityType.CATEGORY, validFrom = null)
            index("Vyperte si polštář a peřinu")
            index("Výběr polštáře")

            listOf("migréna", "migréně", "migrény", "migrénou", "MIGRENA").forEach {
                search(it).shouldContainExactly("Odpočinek a nabírání energie při migréně")
            }
            listOf("spánek", "spánku", "spánkem", "spánkové", "spánkový", "spanek").forEach {
                search(it).shouldContainExactlyInAnyOrder("Spánkové improvizace", "Záchrana spánku na dovolené", "Spánek")
            }
            listOf("polštář", "polštáře", "polštářem", "polstar").forEach {
                search(it).shouldContainExactlyInAnyOrder("Vyperte si polštář a peřinu", "Výběr polštáře")
            }
        }

        "exact matches and titles are first" {
            index("Form in text", description = "Zlepšení spánku")
            index("Exact in text", keywords = "relaxace, spánek")
            index("Form in title: Záchrana spánku")
            index("Exact in title: Spánek")

            search("spánek").shouldContainExactly(
                "Exact in title: Spánek",
                "Form in title: Záchrana spánku",
                "Exact in text",
                "Form in text"
            )
        }

        "all words of the query must be found, prepositions are not required to be complete words of the text" {
            index("Odpočinek při migréně")
            index("Odpočinek na dovolené")

            search("odpočinku a migréna").shouldContainExactly("Odpočinek při migréně")
            search("odpočinek").size shouldBe 2
            search("odpočinek nesmysl").shouldBeEmpty()
        }

        "short words match only whole words and their forms, not parts of other words" {
            index("Sen o moři")
            index("Esenciální oleje a senioři")
            index("Bolest hlavy")
            index("Hlavní zásady")

            search("sen").shouldContainExactly("Sen o moři")
            search("se").shouldBeEmpty()
            search("o").shouldContainExactly("Sen o moři")
            search("hlava").shouldContainExactly("Bolest hlavy")
        }

        "finds parts of words for longer queries, after better matches" {
            index("Neklid v noci")
            index("Klid v duši", type = EntityType.PRODUCT)

            search("klid").shouldContainExactly("Klid v duši", "Neklid v noci")
        }

        "characters with a special meaning in SQL or in regular expressions are harmless" {
            index("Tea")

            listOf("", "  ", "%", "_", ".*", "(", "[a", "\\", "\\m(", "tea|(", "'; --").forEach { query ->
                val expected = if (query.startsWith("tea")) listOf("Tea") else emptyList()
                search(query) shouldBe expected
                repository.getSuggestions(query).map { it.title } shouldBe expected
            }
            search("%%%%").shouldBeEmpty()
        }

        "result contains the publish date, not the time of indexing, and unpublished entries are hidden" {
            index("Tea")
            index("Tea in future", validFrom = Instant.now().plusSeconds(3600))

            repository.search("tea").single().validFrom shouldBe PUBLISHED
        }

        "suggestions prefer titles that start with the query, then parts of titles, then other forms of words" {
            index("Zdravý spánek")
            index("Záchrana spánku")
            index("Spánek seniorů")
            index("Something else", description = "spánek")

            repository.getSuggestions("spánek").map { it.title }.shouldContainExactly("Spánek seniorů", "Zdravý spánek", "Záchrana spánku")
            repository.getSuggestions("spá").size shouldBe 3
            repository.getSuggestions("sp").shouldBeEmpty()
        }
    }) {
    companion object {
        private val PUBLISHED = Instant.parse("2022-01-02T16:33:00Z")
    }
}
