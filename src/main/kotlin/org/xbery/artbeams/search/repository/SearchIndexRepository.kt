package org.xbery.artbeams.search.repository

import org.jooq.*
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.xbery.artbeams.common.repository.AbstractMappingRepository
import org.xbery.artbeams.jooq.schema.tables.records.SearchIndexRecord
import org.xbery.artbeams.jooq.schema.tables.references.SEARCH_INDEX
import org.xbery.artbeams.search.domain.EntityType
import org.xbery.artbeams.search.domain.SearchIndexEntry
import org.xbery.artbeams.search.domain.SearchResult
import org.xbery.artbeams.search.domain.SearchSuggestion
import org.xbery.artbeams.search.repository.mapper.SearchIndexMapper
import org.xbery.artbeams.search.repository.mapper.SearchIndexUnmapper
import tools.jackson.databind.ObjectMapper
import java.time.Instant

/**
 * Repository for search index operations.
 * Autocomplete and search match forms of Czech words ([CzechWordForms]) regardless of case and diacritics.
 * @author Radek Beran
 */
@Repository
class SearchIndexRepository(
    override val dsl: DSLContext,
    override val mapper: SearchIndexMapper,
    override val unmapper: SearchIndexUnmapper,
    private val objectMapper: ObjectMapper
) : AbstractMappingRepository<SearchIndexEntry, SearchIndexRecord>(
        dsl,
        mapper,
        unmapper
    ) {
    override val table: Table<SearchIndexRecord> = SEARCH_INDEX
    override val idField: Field<String?> = SEARCH_INDEX.ID

    /**
     * Find search index entry by entity type and ID.
     */
    fun findByEntity(entityType: EntityType, entityId: String): SearchIndexEntry? =
        dsl
            .selectFrom(table)
            .where(SEARCH_INDEX.ENTITY_TYPE.eq(entityType.name))
            .and(SEARCH_INDEX.ENTITY_ID.eq(entityId))
            .fetchOne(mapper)

    /**
     * Delete search index entry by entity type and ID.
     */
    fun deleteByEntity(entityType: EntityType, entityId: String): Int =
        dsl
            .deleteFrom(table)
            .where(SEARCH_INDEX.ENTITY_TYPE.eq(entityType.name))
            .and(SEARCH_INDEX.ENTITY_ID.eq(entityId))
            .execute()

    /**
     * Get autocomplete suggestions: titles that contain the query or other forms of its words, regardless of case and diacritics.
     */
    fun getSuggestions(query: String, limit: Int = 15): List<SearchSuggestion> {
        if (query.trim().length < 3) {
            return emptyList()
        }

        val validityCondition = validityCondition(Instant.now())
        val normalizedQuery = SearchNormalization.normalize(query)
        val normalizedTitle = SearchNormalization.normalize(SEARCH_INDEX.TITLE)

        return dsl
            .select(
                SEARCH_INDEX.ENTITY_TYPE,
                SEARCH_INDEX.ENTITY_ID,
                SEARCH_INDEX.TITLE,
                SEARCH_INDEX.DESCRIPTION,
                SEARCH_INDEX.SLUG,
                SEARCH_INDEX.METADATA
            ).from(table)
            .where(normalizedTitle.contains(normalizedQuery).or(allWordsMatch(normalizedQuery) { normalizedTitle.likeRegex(it) }))
            .and(validityCondition)
            .orderBy(
                // Prefer prefix matches
                DSL.`when`(normalizedTitle.startsWith(normalizedQuery), 0).`when`(normalizedTitle.contains(normalizedQuery), 1).otherwise(2),
                SEARCH_INDEX.ENTITY_TYPE.asc(),
                SEARCH_INDEX.TITLE.asc()
            ).limit(limit)
            .fetch { record ->
                val metadata = parseMetadata(record[SEARCH_INDEX.METADATA])
                SearchSuggestion(
                    entityType = EntityType.fromString(requireNotNull(record[SEARCH_INDEX.ENTITY_TYPE])),
                    entityId = requireNotNull(record[SEARCH_INDEX.ENTITY_ID]),
                    title = requireNotNull(record[SEARCH_INDEX.TITLE]),
                    description = record[SEARCH_INDEX.DESCRIPTION],
                    slug = requireNotNull(record[SEARCH_INDEX.SLUG]),
                    metadata = metadata
                )
            }
    }

    /**
     * Finds entries that contain all words of the query, also in other forms ([CzechWordForms]), regardless of case and diacritics.
     * Exact matches and matches in the title are first.
     */
    fun search(query: String, limit: Int = 50): List<SearchResult> {
        val normalizedQuery = SearchNormalization.normalize(query)
        val words = CzechWordForms.words(normalizedQuery)
        if (words.isEmpty()) {
            return emptyList()
        }

        val title = SearchNormalization.normalize(SEARCH_INDEX.TITLE)
        val text = SearchNormalization.normalize(
            DSL.concat(DSL.coalesce(SEARCH_INDEX.DESCRIPTION, ""), DSL.inline(" "), DSL.coalesce(SEARCH_INDEX.KEYWORDS, ""))
        )
        val wordsCondition = allWordsMatch(normalizedQuery) { title.likeRegex(it).or(text.likeRegex(it)) }
        // Reason: Parts of words are found too, but only for a longer query. A short one ("sen") is a part of many unrelated words.
        val condition = if (normalizedQuery.length >= MIN_SUBSTRING_LENGTH) {
            wordsCondition.or(title.contains(normalizedQuery)).or(text.contains(normalizedQuery))
        } else {
            wordsCondition
        }
        val phraseScore = if (words.size > 1) score(title.contains(normalizedQuery) to PHRASE_SCORE) else DSL.inline(0)
        val rank = words.fold(phraseScore) { sum, word -> sum.plus(wordScore(word, title, text)) }.`as`("rank")

        return dsl
            .select(
                SEARCH_INDEX.ENTITY_TYPE,
                SEARCH_INDEX.ENTITY_ID,
                SEARCH_INDEX.TITLE,
                SEARCH_INDEX.DESCRIPTION,
                SEARCH_INDEX.KEYWORDS,
                SEARCH_INDEX.SLUG,
                SEARCH_INDEX.METADATA,
                SEARCH_INDEX.VALID_FROM,
                rank
            ).from(table)
            .where(condition)
            .and(validityCondition(Instant.now()))
            .orderBy(
                rank.desc(),
                DSL.`when`(title.contains(normalizedQuery), 0).otherwise(1),
                SEARCH_INDEX.ENTITY_TYPE.asc(),
                SEARCH_INDEX.MODIFIED.desc()
            ).limit(limit)
            .fetch { record ->
                SearchResult(
                    entityType = EntityType.fromString(requireNotNull(record[SEARCH_INDEX.ENTITY_TYPE])),
                    entityId = requireNotNull(record[SEARCH_INDEX.ENTITY_ID]),
                    title = requireNotNull(record[SEARCH_INDEX.TITLE]),
                    description = record[SEARCH_INDEX.DESCRIPTION],
                    keywords = record[SEARCH_INDEX.KEYWORDS],
                    slug = requireNotNull(record[SEARCH_INDEX.SLUG]),
                    metadata = parseMetadata(record[SEARCH_INDEX.METADATA]),
                    validFrom = record[SEARCH_INDEX.VALID_FROM],
                    rank = record[rank]
                )
            }
    }

    private fun allWordsMatch(normalizedQuery: String, matches: (String) -> Condition): Condition {
        val words = CzechWordForms.words(normalizedQuery)
        return if (words.isEmpty()) DSL.falseCondition() else DSL.and(words.map { matches(CzechWordForms.formsPattern(it)) })
    }

    private fun wordScore(word: String, title: Field<String?>, text: Field<String?>): Field<Int> {
        val exactPattern = CzechWordForms.exactPattern(word)
        val formsPattern = CzechWordForms.formsPattern(word)
        return score(
            title.likeRegex(exactPattern) to 8,
            title.likeRegex(formsPattern) to 4,
            text.likeRegex(exactPattern) to 2,
            text.likeRegex(formsPattern) to 1
        )
    }

    /** Score of the first condition that is met, otherwise 0. */
    private fun score(vararg scores: Pair<Condition, Int>): Field<Int> =
        DSL.case_().`when`(scores.first().first, DSL.inline(scores.first().second)).let { firstCase ->
            scores.drop(1).fold(firstCase) { case, (condition, score) -> case.`when`(condition, DSL.inline(score)) }.otherwise(DSL.inline(0))
        }

    /**
     * Delete all search index entries.
     */
    fun deleteAll(): Int =
        dsl.deleteFrom(table).execute()

    /**
     * Get count of indexed entities by type.
     */
    fun countByEntityType(entityType: EntityType): Long =
        dsl
            .selectCount()
            .from(table)
            .where(SEARCH_INDEX.ENTITY_TYPE.eq(entityType.name))
            .fetchOne(0, Long::class.java) ?: 0L

    private fun validityCondition(validityDate: Instant): Condition =
        SEARCH_INDEX.VALID_FROM.isNull
            .or(SEARCH_INDEX.VALID_FROM.lessOrEqual(validityDate))
            .and(
                SEARCH_INDEX.VALID_TO.isNull
                    .or(SEARCH_INDEX.VALID_TO.greaterOrEqual(validityDate))
            )

    private fun parseMetadata(jsonString: String?): Map<String, Any?> = jsonString?.let {
        try {
            @Suppress("UNCHECKED_CAST")
            objectMapper.readValue(it, Map::class.java) as Map<String, Any?>
        } catch (e: Exception) {
            emptyMap()
        }
    } ?: emptyMap()

    companion object {
        private const val MIN_SUBSTRING_LENGTH = 4
        private const val PHRASE_SCORE = 8
    }
}
