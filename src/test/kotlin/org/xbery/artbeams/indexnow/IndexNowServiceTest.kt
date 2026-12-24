package org.xbery.artbeams.indexnow

import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.springframework.core.task.TaskRejectedException
import org.springframework.http.ResponseEntity
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.domain.ArticleSavedEvent
import org.xbery.artbeams.common.assets.domain.Validity
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.indexnow.controller.IndexNowKeyController
import org.xbery.artbeams.indexnow.service.IndexNowApi
import org.xbery.artbeams.indexnow.service.IndexNowConfig
import org.xbery.artbeams.indexnow.service.IndexNowListener
import org.xbery.artbeams.indexnow.service.IndexNowRequest
import org.xbery.artbeams.indexnow.service.IndexNowService
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.web.PublicContentService
import java.time.Instant

/**
 * @author Radek Beran
 */
class IndexNowServiceTest :
    StringSpec({
        "published article is sent to all search engines" {
            val sent = submissions { articleSaved(article) }

            sent.map { it.first } shouldBe listOf("https://a.example/indexnow", "https://b.example/indexnow")
            sent.first().second shouldBe IndexNowRequest(
                "www.example.com",
                KEY,
                "https://www.example.com/$KEY.txt",
                listOf("https://www.example.com/clanek")
            )
        }

        "product and the article with its text are sent as the product page" {
            listOf(
                submissions { articleSaved(article.copy(slug = "ebook", showOnBlog = false)) },
                submissions { productSaved(product) }
            ).forEach { sent -> sent.first().second.urlList shouldBe listOf("https://www.example.com/produkt/ebook") }
        }

        "pages that are not public are not sent" {
            val tomorrow = Instant.now().plusSeconds(86400)
            listOf(
                article.copy(draft = true),
                article.copy(courseId = "c1"),
                article.copy(showOnBlog = false),
                article.copy(slug = "ebook-podekovani"),
                article.copy(validity = Validity(tomorrow, null))
            ).forEach { submissions { articleSaved(it) }.shouldBeEmpty() }
            submissions { productSaved(Product.Empty.copy(slug = "bez-stranky")) }.shouldBeEmpty()
        }

        "nothing is sent without a valid key" {
            listOf("", "short", "not/allowed/characters").forEach { key ->
                submissions(key) { articleSaved(article) }.shouldBeEmpty()
            }
        }

        "failure of one search engine is ignored and the others are notified" {
            val api = mockk<IndexNowApi>()
            var notified = 0
            every { api.submit("https://a.example/indexnow", any()) } throws ResourceAccessException("down")
            every { api.submit("https://b.example/indexnow", any()) } answers { notified++ }

            shouldNotThrowAny { service(api, KEY).articleSaved(article) }

            notified shouldBe 1
        }

        "saving continues when the notification cannot be scheduled" {
            val service = mockk<IndexNowService> { every { articleSaved(any()) } throws TaskRejectedException("full") }

            shouldNotThrowAny { IndexNowListener(service).onArticleSaved(ArticleSavedEvent(article)) }
        }

        "key file is served only for the configured key" {
            val controller = IndexNowKeyController(mockk(relaxed = true), IndexNowConfig(KEY, ""))
            val request = MockHttpServletRequest("GET", "/x.txt")

            (controller.keyFile(request, KEY) as ResponseEntity<*>).body shouldBe KEY
            (controller.keyFile(request, "another-key") as ModelAndView).viewName shouldBe "error404"
        }
    }) {
    companion object {
        private const val KEY = "test-key-12345678"
        private val article = Article.Empty.copy(
            slug = "clanek",
            showOnBlog = true,
            draft = false,
            validity = Validity(Instant.EPOCH, null)
        )
        private val product = Product.Empty.copy(slug = "ebook")

        private fun service(api: IndexNowApi, key: String): IndexNowService = IndexNowService(
            IndexNowConfig(key, "https://a.example/indexnow, https://b.example/indexnow"),
            api,
            mockk<AppConfig> { every { requireConfig("web.baseUrl") } returns "https://www.example.com/" },
            mockk<ProductService> {
                every { findBySlug(any()) } returns null
                every { findBySlug("ebook") } returns product
            },
            mockk<PublicContentService> {
                every { isPublicPage(any()) } returns false
                every { hasDetailPage(any()) } answers { firstArg<Product>().slug == "ebook" }
            }
        )

        private fun submissions(key: String = KEY, action: IndexNowService.() -> Unit): List<Pair<String, IndexNowRequest>> {
            val sent = mutableListOf<Pair<String, IndexNowRequest>>()
            val api = mockk<IndexNowApi> { every { submit(any(), any()) } answers { sent += firstArg<String>() to secondArg() } }
            service(api, key).action()
            return sent
        }
    }
}
