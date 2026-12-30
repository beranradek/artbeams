package org.xbery.artbeams.products.service

import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.xbery.artbeams.articles.ArticleTestServices
import org.xbery.artbeams.articles.repository.ArticleRepository
import org.xbery.artbeams.common.error.InvalidInputException
import org.xbery.artbeams.products.domain.EditedProduct
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.repository.ProductRepository

class ProductServiceImplTest :
    StringSpec({
        val stored = Product.Empty.let { it.copy(common = it.common.copy(id = "p1"), slug = "kniha", title = "Kniha") }

        lateinit var products: ProductRepository
        lateinit var articles: ArticleRepository
        lateinit var service: ProductServiceImpl

        beforeTest {
            products = mockk {
                every { existsWithSlug(any()) } answers { firstArg<String>() == "kniha" }
                every { requireById("p1") } returns stored
                every { create(any()) } answers { firstArg() }
                every { update(any<Product>()) } answers { firstArg() }
            }
            // The page of the product is a public article with its slug
            articles = mockk { every { existsPublicOrScheduled(any()) } answers { firstArg<String>() in setOf("clanek", "kniha") } }
            service = ProductServiceImpl(products, articles, mockk(relaxed = true), mockk(relaxed = true))
        }

        fun save(edited: EditedProduct) = service.saveProduct(edited, ArticleTestServices.ctx("editor"))

        fun newProduct(slug: String) = Product.Empty.toEdited().copy(slug = slug, title = "Novy")

        "a product with a free slug is saved" {
            save(newProduct("novy"))?.slug shouldBe "novy"
            save(stored.toEdited().copy(slug = "novy"))?.slug shouldBe "novy"
        }

        "a product with a public page can be changed" {
            shouldNotThrowAny { save(stored.toEdited().copy(title = "Nova kniha")) }?.title shouldBe "Nova kniha"
        }

        "a new product cannot take the address of a public article or of another product" {
            shouldThrow<InvalidInputException> { save(newProduct("clanek")) }.message shouldContain "A public article has the slug clanek"
            shouldThrow<InvalidInputException> { save(newProduct("kniha")) }.message shouldContain "Another product has the slug kniha"
            verify(exactly = 0) { products.create(any()) }
        }

        "a change of the slug has the same rule" {
            shouldThrow<InvalidInputException> { save(stored.toEdited().copy(slug = "clanek")) }
            verify(exactly = 0) { products.update(any<Product>()) }
        }
    })
