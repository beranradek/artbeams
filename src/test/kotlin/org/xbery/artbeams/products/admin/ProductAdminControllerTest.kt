package org.xbery.artbeams.products.admin

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.springframework.mock.web.MockHttpServletRequest
import org.xbery.artbeams.products.domain.EditedProduct
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService

/**
 * @author Radek Beran
 */
class ProductAdminControllerTest :
    StringSpec({
        "sale availability and return period are read from the form" {
            // The switch in the form sends a hidden "false" and "true" only when it is on
            save(availableForSale = arrayOf("false", "true"), returnPeriodDays = "14").let {
                it.availableForSale shouldBe true
                it.returnPeriodDays shouldBe 14
            }
            save(availableForSale = arrayOf("false"), returnPeriodDays = "").let {
                it.availableForSale shouldBe false
                it.returnPeriodDays shouldBe null
            }
        }

        "waitlist mailing group is read from the form and saved without spaces" {
            val edited = save(availableForSale = arrayOf("false"), returnPeriodDays = "", waitlistMailingGroupId = " 123 ")

            Product.Empty.updatedWith(edited, "u1").let {
                it.waitlistMailingGroupId shouldBe "123"
                it.toEdited().waitlistMailingGroupId shouldBe "123"
            }
            Product.Empty.updatedWith(edited.copy(waitlistMailingGroupId = " "), "u1").waitlistMailingGroupId shouldBe null
        }
    }) {
    companion object {
        private fun save(availableForSale: Array<String>, returnPeriodDays: String, waitlistMailingGroupId: String = ""): EditedProduct {
            var saved: EditedProduct? = null
            val productService = mockk<ProductService> {
                every { saveProduct(any(), any()) } answers {
                    saved = firstArg()
                    Product.Empty
                }
            }
            val request = MockHttpServletRequest("POST", "/admin/products/save").apply {
                mapOf("id" to "p1", "slug" to "kniha", "title" to "Kniha", "fileName" to "", "priceRegularAmount" to "490")
                    .forEach { (name, value) -> addParameter("product-$name", value) }
                addParameter("product-availableForSale", *availableForSale)
                addParameter("product-returnPeriodDays", returnPeriodDays)
                addParameter("product-waitlistMailingGroupId", waitlistMailingGroupId)
            }

            ProductAdminController(mockk(), productService, mockk(), mockk(relaxed = true)).save(request) shouldBe "redirect:/admin/products"

            return requireNotNull(saved)
        }
    }
}
