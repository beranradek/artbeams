package org.xbery.artbeams.salespages.service

/** Names of product data that can be used in the text of a sales page as `{{name}}`. */
object SalesPlaceholders {
    const val PRODUCT_TITLE = "productTitle"
    const val PRICE = "price"
    const val REGULAR_PRICE = "priceRegular"
    const val RETURN_DAYS = "returnDays"

    val NAMES: Set<String> = linkedSetOf(PRODUCT_TITLE, PRICE, REGULAR_PRICE, RETURN_DAYS)
}
