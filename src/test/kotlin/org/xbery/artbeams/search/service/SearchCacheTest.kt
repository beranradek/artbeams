package org.xbery.artbeams.search.service

import io.kotest.core.spec.style.StringSpec
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.xbery.artbeams.articles.repository.ArticleRepository
import org.xbery.artbeams.categories.repository.CategoryRepository
import org.xbery.artbeams.config.CachingConfig
import org.xbery.artbeams.products.repository.ProductRepository
import org.xbery.artbeams.search.repository.SearchIndexRepository
import java.util.function.Supplier

/**
 * @author Radek Beran
 */
class SearchCacheTest :
    StringSpec({
        "results are cached until the search index changes" {
            val repository = mockk<SearchIndexRepository>(relaxed = true) { every { search(any(), any()) } returns emptyList() }
            AnnotationConfigApplicationContext().use { context ->
                context.register(CachingConfig::class.java, SearchService::class.java, SearchIndexer::class.java)
                context.registerBean(SearchIndexRepository::class.java, Supplier { repository })
                context.registerBean(ArticleRepository::class.java, Supplier { mockk<ArticleRepository>(relaxed = true) })
                context.registerBean(CategoryRepository::class.java, Supplier { mockk<CategoryRepository>(relaxed = true) })
                context.registerBean(ProductRepository::class.java, Supplier { mockk<ProductRepository>(relaxed = true) })
                context.refresh()
                val service = context.getBean(SearchService::class.java)

                repeat(2) { service.search("spánek") }
                verify(exactly = 1) { repository.search("spánek", any()) }

                context.getBean(SearchIndexer::class.java).deleteArticle("a1")
                service.search("spánek")
                verify(exactly = 2) { repository.search("spánek", any()) }
            }
        }
    })
