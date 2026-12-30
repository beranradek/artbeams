package org.xbery.artbeams.common.seo

import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.categories.domain.Category
import org.xbery.artbeams.products.domain.Product
import java.math.RoundingMode
import java.time.format.DateTimeFormatter

/**
 * Generator for JSON-LD structured data for SEO/GEO optimization. Supports Schema.org vocabularies
 * for articles, authors, breadcrumbs, and website metadata.
 *
 * @author Radek Beran
 */
object StructuredDataGenerator {
    private const val DEFAULT_SELLING_COUNTRY = "CZ"

    /**
     * Generates JSON-LD structured data for a blog article. Implements Schema.org BlogPosting type
     * for optimal GEO (Generative Engine Optimization).
     *
     * @param article The article to generate structured data for
     * @param categories List of categories the article belongs to
     * @param siteUrl Base URL of the website (e.g., "https://artbeams.com")
     * @param identity author and publisher of the article
     * @return JSON-LD string ready to be embedded in a script tag
     */
    fun generateArticleJsonLd(
        article: Article,
        categories: List<Category>,
        siteUrl: String,
        identity: SiteIdentity
    ): String {
        val isoFormatter = DateTimeFormatter.ISO_INSTANT
        val wordCount = countWords(article.body)

        return """
{
  "@context": "https://schema.org",
  "@type": "BlogPosting",
  "headline": "${escapeJson(article.title)}",
  "description": "${escapeJson(article.perex)}",
  ${if (article.image != null) "\"image\": \"$siteUrl/media/${escapeJson(article.image)}?size=1200\"," else ""}
  "datePublished": "${isoFormatter.format(article.validity.validFrom)}",
  "dateModified": "${isoFormatter.format(article.common.modified)}",
  "author": ${SiteIdentity.toJson(identity.person)},
  "publisher": ${SiteIdentity.toJson(identity.organization)},
  "mainEntityOfPage": {
    "@type": "WebPage",
    "@id": "$siteUrl/${article.slug}"
  },
  ${if (categories.isNotEmpty()) "\"articleSection\": \"${escapeJson(categories.first().title)}\"," else ""}
  ${if (article.keywords.isNotBlank()) "\"keywords\": \"${escapeJson(article.keywords)}\"," else ""}
  "wordCount": $wordCount,
  "inLanguage": "cs-CZ"
}
            """.trimIndent()
    }

    /**
     * Generates JSON-LD breadcrumb structured data. Helps search engines and LLMs understand site
     * hierarchy.
     *
     * @param items List of breadcrumb items as (name, url) pairs
     * @return JSON-LD string for breadcrumb navigation
     */
    fun generateBreadcrumbJsonLd(items: List<Pair<String, String>>): String {
        val itemListElements =
            items
                .mapIndexed { index, (name, url) ->
                    """
  {
    "@type": "ListItem",
    "position": ${index + 1},
    "name": "${escapeJson(name)}",
    "item": "$url"
  }
                    """.trimIndent()
                }.joinToString(",\n")

        return """
{
  "@context": "https://schema.org",
  "@type": "BreadcrumbList",
  "itemListElement": [
$itemListElements
  ]
}
            """.trimIndent()
    }

    /**
     * Generates JSON-LD structured data for a product detail page. Uses Schema.org Product + Offer.
     */
    fun generateProductJsonLd(
        product: Product,
        pageUrl: String,
        description: String,
        imageUrl: String?,
        siteName: String,
        logoUrl: String
    ): String {
        // Reason: A product that cannot be ordered yet is OutOfStock. PreOrder would promise that orders are accepted.
        val availability = if (product.available) "InStock" else "OutOfStock"
        val returnPolicy = if (product.price.isZero()) "" else ",\n${returnPolicyField(product.returnPeriodDays ?: 0)}"
        val offers =
            """
  "offers": {
    "@type": "Offer",
    "url": "$pageUrl",
    "priceCurrency": "${escapeJson(product.price.currency)}",
    "price": "${product.price.price.setScale(2, RoundingMode.HALF_UP)}",
    "availability": "https://schema.org/$availability",
    "shippingDetails": {
      "@type": "OfferShippingDetails",
      "shippingRate": {
        "@type": "MonetaryAmount",
        "value": 0,
        "currency": "${escapeJson(product.price.currency)}"
      },
      "shippingDestination": {
        "@type": "DefinedRegion",
        "addressCountry": "$DEFAULT_SELLING_COUNTRY"
      },
      "deliveryTime": {
        "@type": "ShippingDeliveryTime",
        "handlingTime": {
          "@type": "QuantitativeValue",
          "minValue": 0,
          "maxValue": 0,
          "unitCode": "DAY"
        },
        "transitTime": {
          "@type": "QuantitativeValue",
          "minValue": 0,
          "maxValue": 0,
          "unitCode": "DAY"
        }
      }
    }$returnPolicy
  }
            """.trimIndent()

        val imageField =
            if (imageUrl != null && imageUrl.isNotBlank()) {
                "\"image\": \"${escapeJson(imageUrl)}\","
            } else {
                ""
            }

        return """
{
  "@context": "https://schema.org",
  "@type": "Product",
  "name": "${escapeJson(product.title)}",
  "url": "$pageUrl",
  $imageField
  "description": "${escapeJson(description)}",
$offers,
  "brand": {
    "@type": "Brand",
    "name": "${escapeJson(siteName)}"
  },
  "publisher": {
    "@type": "Organization",
    "name": "${escapeJson(siteName)}",
    "logo": {
      "@type": "ImageObject",
      "url": "$logoUrl"
    }
  },
  "inLanguage": "cs-CZ"
}
            """.trimIndent()
    }

    /**
     * Generates JSON-LD for the website entity. Should be included on the homepage and optionally on
     * other pages.
     *
     * @param siteName Name of the website
     * @param siteUrl Base URL of the website
     * @param description Website description
     * @param searchUrl Optional search URL template (e.g., "/hledani?q={search_term_string}")
     * @return JSON-LD string for website metadata
     */
    fun generateWebsiteJsonLd(
        siteName: String,
        siteUrl: String,
        description: String,
        searchUrl: String? = null
    ): String {
        val searchAction =
            if (searchUrl != null) {
                """,
  "potentialAction": {
    "@type": "SearchAction",
    "target": {
      "@type": "EntryPoint",
      "urlTemplate": "$siteUrl$searchUrl"
    },
    "query-input": "required name=search_term_string"
  }"""
            } else {
                ""
            }

        return """
{
  "@context": "https://schema.org",
  "@type": "WebSite",
  "name": "${escapeJson(siteName)}",
  "url": "$siteUrl",
  "description": "${escapeJson(description)}"$searchAction
}
            """.trimIndent()
    }

    /**
     * Generates JSON-LD for FAQ structured data. Useful for articles that contain question-answer
     * pairs.
     *
     * @param faqs List of (question, answer) pairs
     * @return JSON-LD string for FAQ page
     */
    fun generateFaqJsonLd(faqs: List<Pair<String, String>>): String {
        val faqItems =
            faqs.joinToString(",\n") { (question, answer) ->
                """
  {
    "@type": "Question",
    "name": "${escapeJson(question)}",
    "acceptedAnswer": {
      "@type": "Answer",
      "text": "${escapeJson(answer)}"
    }
  }
                """.trimIndent()
            }

        return """
{
  "@context": "https://schema.org",
  "@type": "FAQPage",
  "mainEntity": [
$faqItems
  ]
}
            """.trimIndent()
    }

    private fun returnPolicyField(returnPeriodDays: Int): String {
        val conditions =
            if (returnPeriodDays > 0) {
                """"returnPolicyCategory": "https://schema.org/MerchantReturnFiniteReturnWindow",
      "merchantReturnDays": $returnPeriodDays,
      "returnFees": "https://schema.org/FreeReturn""""
            } else {
                """"returnPolicyCategory": "https://schema.org/MerchantReturnNotPermitted""""
            }
        return """    "hasMerchantReturnPolicy": {
      "@type": "MerchantReturnPolicy",
      "applicableCountry": "$DEFAULT_SELLING_COUNTRY",
      $conditions
    }"""
    }

    /** Escapes special characters in JSON strings. */
    private fun escapeJson(text: String): String = text
        .replace("\\", "\\\\")
        .replace("<", "\\u003c") // Reason: JSON-LD is printed into a script element, a value must not be able to close it
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
        .replace("\t", "\\t")
        .replace("\b", "\\b")
        .replace("\u000C", "\\f")

    /** Counts words in HTML content by stripping tags first. */
    private fun countWords(html: String): Int = html
        .replace(Regex("<[^>]*>"), " ") // Remove HTML tags
        .replace(Regex("&[^;]+;"), " ") // Remove HTML entities
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .size
}
