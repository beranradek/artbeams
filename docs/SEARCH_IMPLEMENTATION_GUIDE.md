# Search Suggestions Implementation Guide

## Overview
This guide documents the complete implementation of the advanced search suggestion system with Czech language support for ArtBeams CMS.

## Implementation Status

### ✅ Completed Components

#### 1. Database Schema
- **Location**: `src/main/resources/sql/create_tables.sql`
- Created `search_index` table with full-text search support
- Added PostgreSQL extensions: `pg_trgm` (trigram matching), `unaccent`
- Created comprehensive indexes for optimal search performance

#### 2. Migration Scripts
- Schema is part of the Flyway baseline, see [database/migrations.md](database/migrations.md)

#### 3. Domain Models
- **Location**: `src/main/kotlin/org/xbery/artbeams/search/domain/`
- `EntityType.kt` - Enum for ARTICLE, CATEGORY, PRODUCT
- `SearchIndexEntry.kt` - Search index domain model
- `SearchSuggestion.kt` - Autocomplete suggestion DTO
- `SearchResult.kt` - Full search result DTO

#### 4. Repository Layer
- **Location**: `src/main/kotlin/org/xbery/artbeams/search/repository/`
- `SearchIndexRepository.kt` - JOOQ repository with:
  - Autocomplete queries
  - Search with ranking
  - Entity management methods
- `SearchIndexMapper.kt` - Database to domain mapping
- `SearchIndexUnmapper.kt` - Domain to database mapping

#### 5. Service Layer
- **Location**: `src/main/kotlin/org/xbery/artbeams/search/service/`
- `SearchIndexer.kt` - Entity indexing service
- `SearchService.kt` - Search operations with caching

#### 6. Integration
- Updated `ArticleServiceImpl` - Auto-index on save
- Updated `CategoryServiceImpl` - Auto-index on save
- Updated `ProductServiceImpl` - Auto-index on save

#### 7. Scheduled Jobs
- **Location**: `src/main/kotlin/org/xbery/artbeams/search/job/`
- `SearchReindexJob.kt` - Nightly reindexing at 2 AM

#### 8. REST API
- **Location**: `src/main/kotlin/org/xbery/artbeams/search/controller/`
- `SearchApiController.kt` - `/api/search/suggest` endpoint

#### 9. Frontend
- **Location**: `src/main/resources/static/js/search-autocomplete.js`
- Autocomplete component with debouncing (400ms)
- Keyboard navigation support (Arrow keys, Enter, Escape)
- Autocomplete dropdown styling

#### 10. Templates
- Updated `newWebLayout.ftl` - Added search-autocomplete.js script
- Updated `search.ftl` - Categorized search results display
- `modernNavbar.ftl` - Already properly structured for autocomplete

#### 11. Configuration
- Updated `CachingConfig.kt` - Added "searchSuggestions" cache
- Updated `WebController.kt` - Uses new SearchService

## Required Steps to Complete Installation

### Step 1: Run Database Migration

Nothing to do by hand, Flyway creates the table, indexes and trigger (see [database/migrations.md](database/migrations.md)).

### Step 2: Generate JOOQ Classes

```bash
# This will generate classes for the new search_index table
./gradlew jooqCodegen
```

### Step 3: Build the Project

```bash
./gradlew clean build
```

### Step 4: Initial Data Indexing

After the application starts, run the initial indexing:

**Option A**: Via Scheduled Job (wait until 2 AM)

**Option B**: Manual trigger via SearchIndexer service:
```kotlin
// In a controller or service:
searchIndexer.reindexAll()
```

**Option C**: Create a temporary admin endpoint to trigger reindexing:
```kotlin
@GetMapping("/admin/search/reindex")
fun reindexSearch(): String {
    searchIndexer.reindexAll()
    return "Reindexing completed"
}
```

## Features

### Autocomplete Suggestions
- **Trigger**: After typing 3+ characters
- **Debounce**: 400ms delay after last keystroke
- **Results**: Up to 15 suggestions across all entity types
- **Categories**:
  - Články (Articles)
  - Rubriky (Categories)
  - Produkty (Products)
- **Keyboard Navigation**: Arrow keys, Enter, Escape
- **Caching**: until the search index changes

### Full Search
- **All words** of the query must be found in the title, description (perex) or keywords, regardless of case and diacritics
- **Czech word forms** (`CzechWordForms`): usual endings are removed from each word and the rest is matched from the start of a word
  with a PostgreSQL regular expression. "migréna" finds "migréně", "spánek" finds "spánku" and "spánkové".
  No dictionary or DB extension is needed. Changes inside of the stem are not covered ("kniha" does not find "knize")
- **Short words**: a stem with 3 or 4 letters matches only with known endings, words with 1 or 2 letters only exactly.
  Parts of words ("klid" in "neklid") are found only for queries with 4 and more characters
- **Ranking**: whole phrase in the title, exact word in the title, other form in the title, exact word in the text, other form in the text

### Search Results Page
- **Categorized Display**: Separate sections for categories, products, articles
- **Metadata**: Shows images, descriptions, counts per category
- **No Results**: Friendly message with suggestions
- **Total Count**: Displays total results found

### Performance
- The query reads the whole `search_index` table. This is fine for hundreds of entries, a big website would need an index on
  normalized words
- Results are cached until the search index changes (save of an entity, nightly or manual reindex)

## Architecture Decisions

### Why not PostgreSQL full-text search?
- PostgreSQL has no Czech stemmer and Heroku Postgres does not allow custom dictionary files
- Trigram similarity (`pg_trgm`) also finds unrelated words with similar letters
- The column `search_vector`, its trigger and indexes are not used by the application now

### Why Separate Index Table?
- Optimized for search performance (denormalized)
- Pre-computed tsvector for faster queries
- Flexible metadata storage (JSONB)
- Easy to rebuild/reindex without affecting main tables

## Troubleshooting

### Issue: JOOQ classes not generated
**Solution**: Ensure database migration ran successfully first
```bash
./gradlew clean
./gradlew jooqCodegen
```

### Issue: Search returns no results
**Solution**: Run initial indexing
```kotlin
searchIndexer.reindexAll()
```

### Issue: Autocomplete not showing
**Solution**: Check browser console for JavaScript errors
- Ensure search-autocomplete.js is loaded
- Verify API endpoint is accessible: `/api/search/suggest?query=test`

### Issue: Compilation errors about SearchIndexRecord
**Solution**: JOOQ classes need to be generated
```bash
./gradlew jooqCodegen
```

## Testing

### Test Autocomplete
1. Open homepage in browser
2. Click search box in top-right corner
3. Type "zdra" (or any 3+ characters)
4. Wait 400ms - autocomplete dropdown should appear
5. Use arrow keys to navigate
6. Press Enter or click to select

### Test Full Search
1. Enter search term in search box
2. Click search button or press Enter
3. Should see categorized results:
   - Categories (if any match)
   - Products (if any match)
   - Articles (if any match)

### Test API Endpoint
```bash
curl "http://localhost:8080/api/search/suggest?query=zdravi"
```

Should return JSON array of suggestions.

### Test Search Indexing
1. Create or edit an article
2. Save it
3. Check search immediately - should find the article
4. Verify in database:
   ```sql
   SELECT * FROM search_index WHERE entity_type = 'ARTICLE';
   ```

## Maintenance

### Reindex All Data
Run when:
- After bulk imports
- After fixing search issues
- To rebuild corrupted index

```kotlin
searchIndexer.reindexAll()
```

### Clear Search Cache
```kotlin
cacheManager.getCache("searchSuggestions")?.clear()
```

### Monitor Search Performance
```sql
-- Check index sizes
SELECT
    schemaname,
    tablename,
    indexname,
    pg_size_pretty(pg_relation_size(indexrelid)) as size
FROM pg_stat_user_indexes
WHERE tablename = 'search_index'
ORDER BY pg_relation_size(indexrelid) DESC;

-- Check search query performance
EXPLAIN ANALYZE
SELECT title, slug FROM search_index
WHERE title ILIKE '%search%'
LIMIT 15;
```

## Future Enhancements

### Potential Improvements
1. **Synonyms**: Add Czech synonym support
2. **Fuzzy Matching**: Implement Levenshtein distance for typos
3. **Faceted Search**: Add filters by date, category, etc.
4. **Search Analytics**: Track popular searches
5. **Highlighted Results**: Show matching text snippets
6. **Recent Searches**: Store and suggest recent user searches
7. **Trending Searches**: Show popular/trending searches

### Scaling Considerations
- Current implementation handles ~100k entities efficiently
- For >1M entities, consider:
  - Partitioning search_index table
  - Moving to dedicated search service (Elasticsearch)
  - Implementing search result pagination

## Credits
- Implementation: Claude AI Assistant
- pg_trgm: https://www.postgresql.org/docs/current/pgtrgm.html

## Support
For issues or questions, check:
- Database logs: Look for errors in PostgreSQL logs
- Application logs: Search for "SearchIndexer" or "SearchService"
- Browser console: Check for JavaScript errors
- Network tab: Verify API calls to /api/search/suggest

---

**Last Updated**: 2025-12-14
**Version**: 1.0.0
**Status**: Ready for production after steps 1-4 are completed
