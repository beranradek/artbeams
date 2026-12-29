package org.xbery.artbeams.articles.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.springframework.cache.CacheManager
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.domain.ArticleSavedEvent
import org.xbery.artbeams.config.CachingConfig

class ArticleCacheListenerTest :
    StringSpec({
        "saved article clears cached articles" {
            AnnotationConfigApplicationContext(CachingConfig::class.java, ArticleCacheListener::class.java).use { context ->
                val cache = requireNotNull(context.getBean(CacheManager::class.java).getCache(Article.CACHE_NAME))
                cache.put("sales-page", Article.Empty)
                cache.get("sales-page") shouldNotBe null

                context.publishEvent(ArticleSavedEvent(Article.Empty))

                cache.get("sales-page") shouldBe null
            }
        }
    })
