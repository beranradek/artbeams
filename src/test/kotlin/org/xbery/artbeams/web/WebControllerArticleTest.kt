package org.xbery.artbeams.web

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.mockk
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.servlet.view.RedirectView
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.categories.domain.Category
import org.xbery.artbeams.categories.service.CategoryService
import org.xbery.artbeams.common.json.ObjectMappers
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService

/**
 * Tests of the public article page.
 * @author Radek Beran
 */
class WebControllerArticleTest :
    StringSpec({
        "categories of the article are not replaced by all categories of the sidebar" {
            val model = article("clanek").shouldBeInstanceOf<ModelAndView>().model

            model["articleCategories"] shouldBe listOf(sleep)
            model["sidebarCategories"] shouldBe listOf(illnesses, sleep)
            model["articleJsonLd"].toString() shouldContain "\"articleSection\": \"Spánek\""
            ObjectMappers.DEFAULT_MAPPER
                .readTree(model["articleJsonLd"].toString())
                .at("/@type")
                .asString() shouldBe "BlogPosting"
        }

        "text of a product is redirected to the product page, with the query string" {
            val view = article("ebook", "utm_source=email&x=%7Ba%7D").shouldBeInstanceOf<RedirectView>()

            val response = MockHttpServletResponse()
            view.render(emptyMap<String, Any>(), MockHttpServletRequest(), response)

            response.status shouldBe HttpStatus.MOVED_PERMANENTLY.value()
            response.getHeader("Location") shouldBe "/produkt/ebook?utm_source=email&x=%7Ba%7D"
        }

        "author page is described as a profile page" {
            val model = article("muj-pribeh").shouldBeInstanceOf<ModelAndView>().model

            val jsonLd = ObjectMappers.DEFAULT_MAPPER.readTree(model["articleJsonLd"].toString())
            jsonLd.at("/@type").asString() shouldBe "ProfilePage"
            jsonLd.at("/mainEntity/@type").asString() shouldBe "Person"
        }
    }) {
    companion object {
        private val illnesses = Category.Empty.copy(slug = "nemoci", title = "Nemoci")
        private val sleep = Category.Empty.copy(slug = "spanek", title = "Spánek")

        private val articleService = mockk<ArticleService>(relaxed = true) {
            every { findBySlugPublic(any()) } answers { Article.Empty.copy(slug = firstArg(), title = "Title") }
        }
        private val categoryService = mockk<CategoryService> {
            every { findCategories() } returns listOf(illnesses, sleep)
            every { findCategoriesByArticleId(any()) } returns listOf(sleep)
        }
        private val productService = mockk<ProductService> {
            every { findBySlug(any()) } returns null
            every { findBySlug("ebook") } returns Product.Empty
        }

        private fun article(slug: String, query: String? = null): Any = WebController(
            articleService,
            categoryService,
            mockk(relaxed = true),
            mockk(),
            mockk(relaxed = true),
            mockk(),
            mockk { every { findByEntity(any(), any()) } returns emptyList() },
            productService
        ).article(MockHttpServletRequest("GET", "/$slug").apply { queryString = query }, slug)
    }
}
