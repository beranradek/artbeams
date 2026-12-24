package org.xbery.artbeams.articles.domain

/**
 * Published after an article was stored.
 * @author Radek Beran
 */
data class ArticleSavedEvent(
    val article: Article
)
