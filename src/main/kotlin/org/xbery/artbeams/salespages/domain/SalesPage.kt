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
 * @param notification form for visitors who want a message about the release, null when the page does not have it
 */
data class Offer(
    val state: OfferState,
    val button: String?,
    val notice: String,
    val price: String,
    val isPriceInButton: Boolean,
    val notification: ReleaseNotification? = null
) {
    /** The form is on the page only once, buttons in other places lead to it. */
    val hasForm: Boolean get() = state == OfferState.FREE || notification != null
}

/**
 * Form that adds the visitor to a mailing group. Its heading and text are the notice of the offer.
 *
 * @param button text of the button
 * @param done message after the form was sent
 */
data class ReleaseNotification(
    val mailingGroupId: String,
    val button: String,
    val done: String
)

/**
 * Page of a product made of blocks.
 *
 * @param heroFacts facts shown under the button in the block hero
 * @param formSection index of the section with the form: a subscription of a free product or a notification about the release
 */
data class SalesPage(
    val offer: Offer,
    val sections: List<BlockView>,
    val testimonials: List<Testimonial>,
    val formSection: Int?,
    val heroFacts: BlockView? = null
) {
    fun hasSection(type: String): Boolean = sections.any { it.type == type }
}
