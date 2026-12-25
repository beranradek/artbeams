package org.xbery.artbeams.search.service

import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Service
import org.xbery.artbeams.search.domain.SearchResult
import org.xbery.artbeams.search.domain.SearchSuggestion
import org.xbery.artbeams.search.repository.SearchIndexRepository

/**
 * Service for search operations.
 * Provides autocomplete suggestions and search. Results are cached until the search index changes, see [SearchIndexer].
 * @author Radek Beran
 */
@Service
class SearchService(
    private val searchIndexRepository: SearchIndexRepository
) {
    /**
     * Get autocomplete suggestions for a search query.
     * Matches titles only, for immediate user feedback.
     */
    @Cacheable(SEARCH_SUGGESTIONS_CACHE_NAME, unless = "#query.length() < 3")
    fun getSuggestions(query: String, limit: Int = 15): List<SearchSuggestion> {
        if (query.trim().length < 3) {
            return emptyList()
        }
        return searchIndexRepository.getSuggestions(query.trim(), limit)
    }

    /**
     * Search across all indexed entities, regardless of diacritics and forms of Czech words. The best matches are first.
     */
    @Cacheable(SEARCH_RESULTS_CACHE_NAME, unless = "#query.length() < 3")
    fun search(query: String, limit: Int = 50): List<SearchResult> = searchIndexRepository.search(query, limit)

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
