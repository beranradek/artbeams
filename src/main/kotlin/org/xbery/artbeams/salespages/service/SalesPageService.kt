package org.xbery.artbeams.salespages.service

import org.springframework.stereotype.Service
import org.xbery.artbeams.blocks.domain.Block
import org.xbery.artbeams.blocks.service.BlockParser
import org.xbery.artbeams.blocks.service.BlockRenderer
import org.xbery.artbeams.blocks.service.Placeholders
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.salespages.domain.Offer
import org.xbery.artbeams.salespages.domain.OfferState
import org.xbery.artbeams.salespages.domain.SalesPage
import org.xbery.artbeams.testimonials.service.TestimonialService

/**
 * Prepares the page of a product from a text with blocks and data of the product.
 * @author Radek Beran
 */
@Service
class SalesPageService(
    private val blockParser: BlockParser,
    private val blockRenderer: BlockRenderer,
    private val testimonialService: TestimonialService
) {
    /**
     * @param text text of the page, Markdown with blocks
     * @param hasFaqs whether the product has questions and answers
     * @param state state for which the page is prepared, a preview can show also another one
     */
    fun createPage(product: Product, text: String, hasFaqs: Boolean, state: OfferState = OfferState.of(product)): SalesPage {
        val document = blockParser.parse(text)
        val placeholders = SalesPlaceholders.values(product)
        val testimonials = if (document.blocks.any { it.type.name == SalesBlockTypes.TESTIMONIALS }) {
            testimonialService.findPublished(product.id)
        } else {
            emptyList()
        }
        val offerBlock = document.blocks.firstOrNull { it.type.name == SalesBlockTypes.OFFER }
        val offer = createOffer(product, state, offerBlock, document.linkDefinitions, placeholders)
        val blocks = document.blocks.filter { isShown(it, product, offer, hasFaqs, testimonials.isNotEmpty()) }
        return SalesPage(
            offer = offer,
            sections = blockRenderer.render(blocks, document.linkDefinitions, placeholders),
            testimonials = testimonials,
            formSection = if (state == OfferState.FREE) findFormSection(blocks) else null
        )
    }

    /** A section without its data would be only a heading, or it would promise something that is not true. */
    private fun isShown(block: Block, product: Product, offer: Offer, hasFaqs: Boolean, hasTestimonials: Boolean): Boolean =
        when (block.type.name) {
            SalesBlockTypes.OFFER -> false
            SalesBlockTypes.TESTIMONIALS -> hasTestimonials
            SalesBlockTypes.FAQ -> hasFaqs
            SalesBlockTypes.GUARANTEE -> offer.state != OfferState.FREE && (product.returnPeriodDays ?: 0) > 0
            SalesBlockTypes.PRICE -> offer.state != OfferState.COMING_SOON
            SalesBlockTypes.CTA -> offer.state != OfferState.COMING_SOON || offer.notice.isNotBlank() || block.text.markdown.isNotBlank()
            else -> true
        }

    private fun createOffer(
        product: Product,
        state: OfferState,
        block: Block?,
        linkDefinitions: String,
        placeholders: Map<String, String>
    ) = Offer(
        state = state,
        button = block?.parameter("button")?.let { Placeholders.replaceInText(it, placeholders) },
        notice = block?.let { blockRenderer.render(listOf(it), linkDefinitions, placeholders).single().html }.orEmpty(),
        price = product.price.formatShort(),
        isPriceInButton = state == OfferState.FOR_SALE && block?.parameter("buttonPrice") == "true"
    )

    /** The form is on the page only once, buttons in other places lead to it. */
    private fun findFormSection(blocks: List<Block>): Int? = FORM_PLACES
        .map { name -> blocks.indexOfLast { it.type.name == name } }
        .firstOrNull { it >= 0 }

    private companion object {
        val FORM_PLACES = listOf(SalesBlockTypes.CTA, SalesBlockTypes.PRICE, SalesBlockTypes.HERO)
    }
}
