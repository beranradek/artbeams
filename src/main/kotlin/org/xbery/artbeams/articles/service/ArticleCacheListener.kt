package org.xbery.artbeams.articles.service

import org.springframework.cache.annotation.CacheEvict
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.domain.ArticleSavedEvent
import org.xbery.artbeams.categories.service.CategoryServiceImpl

/**
 * Clears cached articles as soon as an article is stored.
 * Reason: @CacheEvict of the service method does nothing when the later update of the external document fails, so the public page
 * would show the old text.
 * @author Radek Beran
 */
@Component
class ArticleCacheListener {
    @EventListener
    @CacheEvict(value = [Article.CACHE_NAME, CategoryServiceImpl.ARTICLE_CATEGORIES_CACHE_NAME], allEntries = true)
    fun onArticleSaved(@Suppress("UNUSED_PARAMETER") event: ArticleSavedEvent) = Unit
}
