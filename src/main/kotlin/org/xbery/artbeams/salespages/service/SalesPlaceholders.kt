package org.xbery.artbeams.salespages.service

import org.xbery.artbeams.products.domain.Product

/** Names of product data that can be used in the text of a sales page as `{{name}}`. */
object SalesPlaceholders {
    const val PRODUCT_TITLE = "productTitle"
    const val PRICE = "price"
    const val REGULAR_PRICE = "priceRegular"
    const val RETURN_DAYS = "returnDays"

    val NAMES: Set<String> = linkedSetOf(PRODUCT_TITLE, PRICE, REGULAR_PRICE, RETURN_DAYS)

    fun values(product: Product): Map<String, String> = mapOf(
        PRODUCT_TITLE to product.title,
        PRICE to product.price.formatShort(),
        REGULAR_PRICE to product.priceRegular.formatShort(),
        RETURN_DAYS to (product.returnPeriodDays ?: 0).toString()
    )
}
