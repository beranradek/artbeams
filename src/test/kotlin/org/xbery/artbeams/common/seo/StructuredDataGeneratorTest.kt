package org.xbery.artbeams.common.seo

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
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
                pageUrl = "https://www.vysnenezdravi.cz/produkt/${product.slug}",
                description = "Prakticky pruvodce ke spanku",
                imageUrl = null,
                siteName = "Vysnene Zdravi",
                logoUrl = "https://www.vysnenezdravi.cz/media/logo.png",
                available = false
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

        "free product is in stock without return policy" {
            val jsonLd = StructuredDataGenerator.generateProductJsonLd(
                product = Product.Empty,
                pageUrl = "https://www.example.com/produkt/free",
                description = "",
                imageUrl = null,
                siteName = "Example",
                logoUrl = "https://www.example.com/logo.png",
                available = true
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
    })
