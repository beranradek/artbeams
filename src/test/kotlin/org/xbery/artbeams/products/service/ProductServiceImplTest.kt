package org.xbery.artbeams.products.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.xbery.artbeams.config.domain.Config
import org.xbery.artbeams.config.service.ConfigService
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import java.math.BigDecimal

class ProductServiceImplTest :
    StringSpec({
        val paidProduct = Product.Empty.copy(slug = "kniha", priceRegular = Price(BigDecimal("690"), "CZK"))

        "paid product is available only when it is listed in configuration" {
            isAvailable(paidProduct, "jina, kniha") shouldBe true
            isAvailable(paidProduct, "kniha-2") shouldBe false
            isAvailable(paidProduct, "") shouldBe false
            isAvailable(paidProduct, null) shouldBe false
        }

        "free product is always available" {
            isAvailable(paidProduct.copy(priceRegular = Price.ZERO), null) shouldBe true
        }
    }) {
    companion object {
        private fun isAvailable(product: Product, configValue: String?): Boolean {
            val key = ProductServiceImpl.CONFIG_AVAILABLE_PRODUCTS
            val configService = mockk<ConfigService> { every { findByKey(key) } returns configValue?.let { Config(key, it) } }
            return ProductServiceImpl(mockk(), mockk(), configService).isAvailable(product)
        }
    }
}
