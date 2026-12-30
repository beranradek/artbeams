package org.xbery.artbeams.products

import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.comparables.shouldBeEqualComparingTo
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.mockk
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.mcp.McpTestServer
import org.xbery.artbeams.products.admin.ProductAdminController
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.repository.ProductRepository
import org.xbery.artbeams.products.service.ProductService

/** A product with a sales page: a public article with the same slug. Real services and database, both ways of editing. */
@EnabledIf(DockerCondition::class)
class ProductWithSalesPageTest :
    StringSpec({
        lateinit var server: McpTestServer
        lateinit var products: ProductRepository
        lateinit var productId: String
        beforeSpec {
            server = McpTestServer()
            products = server.context.getBean(ProductRepository::class.java)
        }
        afterSpec { server.close() }
        beforeTest {
            server.reset()
            val edited = Product.Empty.toEdited().copy(slug = "kniha", title = "Kniha", priceRegularAmount = 490.toBigDecimal())
            productId = products.create(Product.Empty.updatedWith(edited, "admin")).id
            server.articles.createArticle("Sales page", "kniha")
            server.articles.createArticle("Text", "clanek")
        }

        /** Sends the whole form as the browser does, unchanged fields have their stored values. */
        fun saveInWeb(vararg changes: Pair<String, String>): Any {
            val stored = products.requireById(productId).toEdited()
            val form = mapOf(
                "id" to stored.id,
                "slug" to stored.slug,
                "title" to stored.title,
                "fileName" to "",
                "priceRegularAmount" to "490",
                "availableForSale" to "false",
                "returnPeriodDays" to ""
            ) + changes
            val request = MockHttpServletRequest("POST", "/admin/products/save")
            form.forEach { (name, value) -> request.addParameter("product-$name", value) }
            val components = mockk<ControllerComponents>(relaxed = true)
            return ProductAdminController(products, server.context.getBean(ProductService::class.java), mockk(), components).save(request)
        }

        fun saveByAgent(vararg changes: Pair<String, Any?>) =
            server.callTool(server.connect("admin").access, "product_update", "id" to productId, *changes)

        fun shouldBeChanged() = products.requireById(productId).toEdited().let {
            it.slug shouldBe "kniha"
            it.title shouldBe "Nova kniha"
            requireNotNull(it.priceRegularAmount) shouldBeEqualComparingTo 590.toBigDecimal()
            it.waitlistMailingGroupId shouldBe "123"
        }

        "it is saved in the web administration without a change and with a change of other fields" {
            saveInWeb() shouldBe "redirect:/admin/products"
            saveInWeb("title" to "Nova kniha", "priceRegularAmount" to "590", "waitlistMailingGroupId" to "123") shouldBe "redirect:/admin/products"
            shouldBeChanged()
        }

        "it is saved by an agent without a change and with a change of other fields" {
            saveByAgent().isError shouldBe false
            saveByAgent("slug" to "kniha").isError shouldBe false
            saveByAgent("title" to "Nova kniha", "price_regular" to 590, "waitlist_mailing_group_id" to "123").isError shouldBe false
            shouldBeChanged()
        }

        "only a new clash is refused, in both ways" {
            val page = saveInWeb("slug" to "clanek") as ModelAndView
            page.model["errorMessage"].toString() shouldContain "A public article has the slug clanek"
            val answer = saveByAgent("slug" to "clanek")
            answer.isError shouldBe true
            answer.data.path("error").stringValue() shouldContain "A public article has the slug clanek"
            products.requireById(productId).slug shouldBe "kniha"
        }
    })
