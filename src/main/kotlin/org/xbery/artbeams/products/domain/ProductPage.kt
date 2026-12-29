package org.xbery.artbeams.products.domain

import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.faq.domain.FaqEntry

/**
 * Data of a public page of a product: its detail or one of its steps (order, confirmation, delivery).
 * @author Radek Beran
 */
data class ProductPage(
    val product: Product,
    /** Article with the text of the page. */
    val article: Article,
    val productJsonLd: String,
    val breadcrumbJsonLd: String,
    /** Null on pages that do not use questions and answers of the product. */
    val faqs: List<FaqEntry>? = null,
    val faqJsonLd: String? = null
) {
    /** Entries of the template model that all pages of products use. */
    fun toModel(): Array<Pair<String, Any?>> = arrayOf(
        "product" to product,
        "article" to article,
        "productJsonLd" to productJsonLd,
        "breadcrumbJsonLd" to breadcrumbJsonLd,
        "faqs" to faqs,
        "faqJsonLd" to faqJsonLd
    )
}
