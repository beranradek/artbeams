package org.xbery.artbeams.products.domain

/**
 * Published after a product was stored.
 * @author Radek Beran
 */
data class ProductSavedEvent(
    val product: Product
)
