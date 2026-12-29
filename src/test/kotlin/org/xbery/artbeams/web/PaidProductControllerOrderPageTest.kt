package org.xbery.artbeams.web

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.mockk
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductPageService
import org.xbery.artbeams.products.service.ProductService
import java.math.BigDecimal

/**
 * Tests of access to the order page of a paid product.
 * @author Radek Beran
 */
class PaidProductControllerOrderPageTest :
    StringSpec({
        "order page of a product that is not for sale redirects to the product page" {
            showOrderPage(product) shouldBe "redirect:/produkt/kniha"
        }

        "order page of a product for sale is shown" {
            val view = showOrderPage(product.copy(availableForSale = true)).shouldBeInstanceOf<ModelAndView>()

            view.viewName shouldBe "productArticle"
            view.model["article"].shouldBeInstanceOf<Article>().slug shouldBe "kniha-objednavka"
        }
    }) {
    companion object {
        private val product = Product.Empty.copy(slug = "kniha", priceRegular = Price(BigDecimal("690"), "CZK"))

        private fun showOrderPage(product: Product): Any = PaidProductController(
            mockk(relaxed = true),
            mockk<ProductService> { every { requireBySlug("kniha") } returns product },
            ProductPageService(
                mockk<ArticleService> { every { findBySlugPublic(any()) } answers { Article.Empty.copy(slug = firstArg()) } },
                mockk(),
                mockk { every { getEntries() } returns emptyMap() }
            ),
            mockk(),
            mockk(),
            mockk(),
            mockk(),
            mockk(),
            mockk(),
            mockk(),
            mockk()
        ).showProductOrder(MockHttpServletRequest("GET", "/produkt/kniha/objednavka"), "kniha")
    }
}
