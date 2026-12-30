package org.xbery.artbeams.common.seo

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.json.ObjectMappers
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import java.math.BigDecimal

class StructuredDataGeneratorTest :
    StringSpec({
        "product that is not sold yet is out of stock, with 30 days for return and shipping details" {
            val product = Product(
                common = AssetAttributes.EMPTY,
                slug = "prakticky-pruvodce-hlubokym-spankem",
                title = "Prakticky pruvodce hlubokym spankem",
                subtitle = "Digitalni produkt",
                fileName = "ebook.pdf",
                listingImage = null,
                image = null,
                confirmationMailingGroupId = null,
                mailingGroupId = null,
                priceRegular = Price(BigDecimal("490"), "CZK"),
                priceDiscounted = null,
                simpleShopProductId = null
            )

            val jsonLd = StructuredDataGenerator.generateProductJsonLd(
                product = product,
                pageUrl = "https://www.mujweb.cz/produkt/${product.slug}",
                description = "Prakticky pruvodce ke spanku",
                imageUrl = null,
                siteName = "Muj Web",
                logoUrl = "https://www.mujweb.cz/media/logo.png"
            )

            jsonLd shouldContain "\"shippingDetails\""
            jsonLd shouldContain "\"@type\": \"OfferShippingDetails\""
            jsonLd shouldContain "\"addressCountry\": \"CZ\""
            jsonLd shouldContain "\"value\": 0"
            jsonLd shouldContain "\"hasMerchantReturnPolicy\""
            jsonLd shouldContain "\"@type\": \"MerchantReturnPolicy\""
            jsonLd shouldContain "\"returnPolicyCategory\": \"https://schema.org/MerchantReturnFiniteReturnWindow\""
            jsonLd shouldContain "\"merchantReturnDays\": 30"
            jsonLd shouldContain "\"availability\": \"https://schema.org/OutOfStock\""
            jsonLd shouldContain "\"price\": \"490.00\""
            ObjectMappers.DEFAULT_MAPPER
                .readTree(jsonLd)
                .get("offers")
                .has("hasMerchantReturnPolicy") shouldBe true
        }

        "availability and return period come from the product" {
            val product = Product.Empty.copy(priceRegular = Price(BigDecimal("490"), "CZK"), availableForSale = true)

            val offers = offers(product.copy(returnPeriodDays = 14))
            offers.get("availability").asString() shouldBe "https://schema.org/InStock"
            offers.at("/hasMerchantReturnPolicy/merchantReturnDays").asInt() shouldBe 14

            listOf(0, null).forEach { days ->
                val policy = offers(product.copy(returnPeriodDays = days)).get("hasMerchantReturnPolicy")
                policy.get("returnPolicyCategory").asString() shouldBe "https://schema.org/MerchantReturnNotPermitted"
                policy.has("merchantReturnDays") shouldBe false
                policy.has("returnFees") shouldBe false
            }
        }

        "free product is in stock without return policy" {
            val jsonLd = StructuredDataGenerator.generateProductJsonLd(
                product = Product.Empty,
                pageUrl = "https://www.example.com/produkt/free",
                description = "",
                imageUrl = null,
                siteName = "Example",
                logoUrl = "https://www.example.com/logo.png"
            )

            val offers = ObjectMappers.DEFAULT_MAPPER.readTree(jsonLd).get("offers")
            offers.get("availability").asString() shouldBe "https://schema.org/InStock"
            offers.has("hasMerchantReturnPolicy") shouldBe false
        }

        "values cannot close the script element that contains JSON-LD" {
            val jsonLd = StructuredDataGenerator.generateFaqJsonLd(listOf("Question </script>" to "<i>zz</i>"))

            jsonLd shouldNotContain "<"
            jsonLd shouldContain "Question \\u003c/script>"
        }

        "no attribute of an article can close the script element or a value of JSON-LD" {
            val text = "x\"</script><i>"
            val article = Article.Empty.copy(slug = "clanek", title = text, perex = text, keywords = text, image = text)
            val identity = SiteIdentity("https://www.example.com", emptyMap())

            val jsonLd = StructuredDataGenerator.generateArticleJsonLd(article, emptyList(), "https://www.example.com", identity)

            jsonLd shouldNotContain "<"
            ObjectMappers.DEFAULT_MAPPER
                .readTree(jsonLd)
                .path("image")
                .stringValue() shouldBe "https://www.example.com/media/$text?size=1200"
        }
    }) {
    companion object {
        private fun offers(product: Product) = ObjectMappers.DEFAULT_MAPPER
            .readTree(StructuredDataGenerator.generateProductJsonLd(product, "https://www.example.com/p", "", null, "Example", "/logo.png"))
            .get("offers")
    }
}
