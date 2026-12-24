package org.xbery.artbeams.search.service

import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Service
import org.xbery.artbeams.search.domain.SearchResult
import org.xbery.artbeams.search.domain.SearchSuggestion
import org.xbery.artbeams.search.repository.SearchIndexRepository

/**
 * Service for search operations.
 * Provides autocomplete suggestions and full-text search.
 * @author Radek Beran
 */
@Service
class SearchService(
    private val searchIndexRepository: SearchIndexRepository
) {
    /**
     * Get autocomplete suggestions for a search query.
     * Fast, trigram-based matching for immediate user feedback.
     * Cached for 1 hour to reduce database load.
     */
    @Cacheable(SEARCH_SUGGESTIONS_CACHE_NAME, unless = "#query.length() < 3")
    fun getSuggestions(query: String, limit: Int = 15): List<SearchSuggestion> {
        if (query.trim().length < 3) {
            return emptyList()
        }
        return searchIndexRepository.getSuggestions(query.trim(), limit)
    }

    /**
     * Perform full-text search across all indexed entities.
     * Uses PostgreSQL's tsvector for comprehensive, ranked results.
     * Falls back to substring matching when Czech stemming is unavailable or finds nothing.
     */
    @Cacheable(SEARCH_RESULTS_CACHE_NAME, unless = "#query.length() < 3")
    fun search(query: String, limit: Int = 50): List<SearchResult> {
        if (query.trim().isEmpty()) {
            return emptyList()
        }

        // Try with 'czech' configuration if available
        val stemmedResults = try {
            searchIndexRepository.search(query.trim(), limit, "czech")
        } catch (e: Exception) {
            emptyList()
        }
        // Reason: Full-text search needs stemming and exact diacritics. Substring search finds also parts of words
        // and words written without diacritics.
        return stemmedResults.ifEmpty { searchIndexRepository.searchWithPrefix(query.trim(), limit) }
    }

    /**
     * Get search statistics (counts by entity type).
     */
    fun getSearchStatistics(): Map<String, Long> = mapOf(
        "articles" to searchIndexRepository.countByEntityType(org.xbery.artbeams.search.domain.EntityType.ARTICLE),
        "categories" to searchIndexRepository.countByEntityType(org.xbery.artbeams.search.domain.EntityType.CATEGORY),
        "products" to searchIndexRepository.countByEntityType(org.xbery.artbeams.search.domain.EntityType.PRODUCT)
    )

    companion object {
        const val SEARCH_SUGGESTIONS_CACHE_NAME = "searchSuggestions"
        const val SEARCH_RESULTS_CACHE_NAME = "searchResults"
    }
}
