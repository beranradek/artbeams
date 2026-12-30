package org.xbery.artbeams.search.repository

import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.xbery.artbeams.common.json.ObjectMappers
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.search.domain.EntityType
import org.xbery.artbeams.search.domain.SearchIndexEntry
import org.xbery.artbeams.search.repository.mapper.SearchIndexMapper
import org.xbery.artbeams.search.repository.mapper.SearchIndexUnmapper
import java.time.Instant

/**
 * Search queries against a throwaway PostgreSQL in Docker with the real schema.
 * @author Radek Beran
 */
@EnabledIf(DockerCondition::class)
class SearchIndexRepositoryTest :
    StringSpec({
        val mapper = ObjectMappers.DEFAULT_MAPPER
        val database = autoClose(TestDatabase())
        val repository = SearchIndexRepository(database.dsl, SearchIndexMapper(mapper), SearchIndexUnmapper(mapper), mapper)

        beforeTest { repository.deleteAll() }

        fun index(title: String, validFrom: Instant = PUBLISHED) {
            repository.create(
                SearchIndexEntry.Empty.copy(
                    id = title.hashCode().toString(),
                    entityType = EntityType.ARTICLE,
                    title = title,
                    slug = "slug",
                    validFrom = validFrom
                )
            )
        }

        fun search(query: String) = repository.search(query).map { it.title }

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
            repository.getSuggestions("tea").map { it.title } shouldBe listOf("Tea")
        }
    }) {
    companion object {
        private val PUBLISHED = Instant.parse("2022-01-02T16:33:00Z")
    }
}
