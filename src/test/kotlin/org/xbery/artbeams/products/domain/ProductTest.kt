package org.xbery.artbeams.products.domain

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.xbery.artbeams.prices.domain.Price
import java.math.BigDecimal

/**
 * @author Radek Beran
 */
class ProductTest :
    StringSpec({
        val paidProduct = Product.Empty.copy(priceRegular = Price(BigDecimal("690"), "CZK"))

        "paid product is not available until it is for sale" {
            paidProduct.available shouldBe false
            paidProduct.copy(availableForSale = true).available shouldBe true
        }

        "free product is always available" {
            Product.Empty.available shouldBe true
            paidProduct.copy(priceDiscounted = Price.ZERO).available shouldBe true
        }

        "availability and return period are kept by editing" {
            val edited = paidProduct.toEdited().copy(availableForSale = true, returnPeriodDays = null)

            val updated = paidProduct.updatedWith(edited, "user-1")

            updated.availableForSale shouldBe true
            updated.returnPeriodDays shouldBe null
            paidProduct.returnPeriodDays shouldBe 30
        }
    })
