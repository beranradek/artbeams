package org.xbery.artbeams.products.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.faq.domain.FaqEntityType
import org.xbery.artbeams.faq.domain.FaqEntry
import org.xbery.artbeams.faq.service.FaqService
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.domain.ProductPage

/**
 * @author Radek Beran
 */
class ProductPageServiceTest :
    StringSpec({
        "description comes from the product, then from the article, then from the website" {
            jsonLd(product.copy(subtitle = "Subtitle"), article.copy(perex = "Perex")) shouldContain "\"description\": \"Subtitle\""
            jsonLd(product.copy(subtitle = " "), article.copy(perex = "Perex")) shouldContain "\"description\": \"Perex\""
            jsonLd(product, article) shouldContain "\"description\": \"About the website\""
        }

        "image has an absolute URL" {
            mapOf(
                "https://cdn.example.com/a.jpg" to "https://cdn.example.com/a.jpg",
                "/media/a.jpg" to "https://example.com/media/a.jpg",
                "media/a.jpg" to "https://example.com/media/a.jpg"
            ).forEach { (image, url) -> jsonLd(product.copy(image = image), article) shouldContain "\"image\": \"$url\"" }
        }

        "image comes from the product, then from its listing, then from the article" {
            val illustrated = article.copy(image = "article.webp")

            jsonLd(product.copy(listingImage = "/list.jpg"), illustrated) shouldContain "https://example.com/list.jpg"
            jsonLd(product, illustrated) shouldContain "https://example.com/media/article.webp?size=1200"
            jsonLd(product, article) shouldNotContain "\"image\""
        }

        "questions are only on the page that asks for them" {
            val withFaqs = service(article).findPageWithFaqs(product, "tea", URL_BASE).shouldNotBeNull()
            withFaqs.faqs shouldBe listOf(faq)
            withFaqs.faqJsonLd.shouldNotBeNull() shouldContain "\"name\": \"Is it hot?\""

            val withoutFaqs = service(article).findPage(product, "tea", URL_BASE).shouldNotBeNull()
            withoutFaqs.faqs.shouldBeNull()
            withoutFaqs.faqJsonLd.shouldBeNull()
        }

        "page without a public article does not exist" {
            service(null).findPage(product, "tea", URL_BASE).shouldBeNull()
            service(null).findPageWithFaqs(product, "tea", URL_BASE).shouldBeNull()
        }
    }) {
    companion object {
        private const val URL_BASE = "https://example.com/"
        private val product = Product.Empty.copy(common = AssetAttributes.EMPTY.copy(id = "p1"), slug = "tea", title = "Tea")
        private val article = Article.Empty.copy(slug = "tea")
        private val faq = FaqEntry(AssetAttributes.EMPTY, FaqEntityType.PRODUCT, "p1", "Is it hot?", "Yes.")

        private fun service(article: Article?) = ProductPageService(
            mockk<ArticleService> { every { findBySlugPublic("tea") } returns article },
            mockk<FaqService> { every { findByEntity(FaqEntityType.PRODUCT, "p1") } returns listOf(faq) },
            mockk { every { getEntries() } returns mapOf("website.description" to "About the website") }
        )

        private fun jsonLd(product: Product, article: Article): String =
            service(article).findPage(product, "tea", URL_BASE).shouldNotBeNull<ProductPage>().productJsonLd
    }
}
