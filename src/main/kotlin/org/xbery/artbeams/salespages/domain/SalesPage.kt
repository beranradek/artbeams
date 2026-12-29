package org.xbery.artbeams.salespages.domain

import org.xbery.artbeams.blocks.domain.BlockView
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.testimonials.domain.Testimonial

/** What a visitor can do with the product now. */
enum class OfferState {
    FOR_SALE,
    COMING_SOON,
    FREE;

    companion object {
        fun of(product: Product): OfferState = when {
            product.price.isZero() -> FREE
            product.available -> FOR_SALE
            else -> COMING_SOON
        }
    }
}

/**
 * Offer of the product, the same in all places of the page.
 *
 * @param button text of the button, null for the default one
 * @param notice HTML shown when the product is not for sale yet
 */
data class Offer(
    val state: OfferState,
    val button: String?,
    val notice: String,
    val price: String,
    val isPriceInButton: Boolean
)

/**
 * Page of a product made of blocks.
 *
 * @param formSection index of the section with the subscription form, only for free products
 */
data class SalesPage(
    val offer: Offer,
    val sections: List<BlockView>,
    val testimonials: List<Testimonial>,
    val formSection: Int?
) {
    fun hasSection(type: String): Boolean = sections.any { it.type == type }
}
