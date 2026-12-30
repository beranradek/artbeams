package org.xbery.artbeams.salespages.service

import org.springframework.stereotype.Service
import org.xbery.artbeams.blocks.domain.Block
import org.xbery.artbeams.blocks.domain.BlockDocument
import org.xbery.artbeams.blocks.domain.BlockProblem
import org.xbery.artbeams.blocks.service.BlockParser
import org.xbery.artbeams.blocks.service.BlockRenderer
import org.xbery.artbeams.blocks.service.GeneralBlockTypes
import org.xbery.artbeams.blocks.service.Placeholders
import org.xbery.artbeams.faq.domain.FaqEntityType
import org.xbery.artbeams.faq.domain.FaqEntry
import org.xbery.artbeams.faq.service.FaqService
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.salespages.domain.Offer
import org.xbery.artbeams.salespages.domain.OfferState
import org.xbery.artbeams.salespages.domain.ReleaseNotification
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
    private val testimonialService: TestimonialService,
    private val faqService: FaqService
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
        val offer = createOffer(product, state, findOfferBlock(document), document.linkDefinitions, placeholders)
        val shownBlocks = document.blocks.filter { isShown(it, product, offer, hasFaqs, testimonials.isNotEmpty()) }
        // Reason: without the block hero, the facts stay on their place.
        val heroFacts = shownBlocks.firstOrNull(::isInHero)?.takeIf { shownBlocks.any { it.type.name == SalesBlockTypes.HERO } }
        val blocks = shownBlocks.filter { it !== heroFacts }
        return SalesPage(
            offer = offer,
            sections = blockRenderer.render(blocks, document.linkDefinitions, placeholders),
            testimonials = testimonials,
            formSection = if (offer.hasForm) findFormSection(blocks) else null,
            heroFacts = heroFacts?.let { blockRenderer.render(listOf(it), document.linkDefinitions, placeholders).single() }
        )
    }

    /** Returns the offer of a page without its sections. */
    fun findOffer(product: Product, text: String): Offer {
        val document = blockParser.parse(text)
        return createOffer(product, OfferState.of(product), findOfferBlock(document), document.linkDefinitions, SalesPlaceholders.values(product))
    }

    /** Returns warnings about blocks that visitors will not see, because the product has no data for them. */
    fun findMissingData(product: Product, document: BlockDocument): List<BlockProblem> = document.blocks.mapNotNull { block ->
        val message = when (block.type.name) {
            SalesBlockTypes.TESTIMONIALS if testimonialService.findPublished(product.id).isEmpty() -> "The product has no published testimonials."
            SalesBlockTypes.FAQ if findFaqs(product).isEmpty() -> "The product has no questions and answers."
            SalesBlockTypes.GUARANTEE if (product.returnPeriodDays ?: 0) <= 0 -> "The product has no return period."
            else -> null
        }
        message?.let { BlockProblem.warning(block.line, "Block \"${block.type.name}\" is not shown. $it") }
    } + findMissingForm(product, document)

    private fun findMissingForm(product: Product, document: BlockDocument): List<BlockProblem> {
        val block = findOfferBlock(document)
        return if (block?.parameter(SalesBlockTypes.NOTIFY_BUTTON) == null || !product.waitlistMailingGroupId.isNullOrBlank()) {
            emptyList()
        } else {
            listOf(
                BlockProblem.warning(
                    block.line,
                    "The form before the release is not shown, only its text. The product has no waitlist mailing group."
                )
            )
        }
    }

    private fun findOfferBlock(document: BlockDocument): Block? = document.blocks.firstOrNull { it.type.name == SalesBlockTypes.OFFER }

    fun findFaqs(product: Product): List<FaqEntry> = faqService.findByEntity(FaqEntityType.PRODUCT, product.id)

    /**
     * Returns simple HTML of the texts, for places that need only the text of the article.
     * Reason: data of the product stay as placeholders, a stored price would be old after its change.
     */
    fun toSimpleHtml(text: String): String {
        val document = blockParser.parse(text)
        val blocks = document.blocks.filter { it.type.name != SalesBlockTypes.OFFER }
        return blockRenderer
            .render(blocks, document.linkDefinitions)
            .flatMap { block -> listOf(block.html) + block.items.map { "<h3>${it.title}</h3>\n${it.html}" } }
            .filter { it.isNotBlank() }
            .joinToString("\n")
    }

    /** A section without its data would be only a heading, or it would promise something that is not true. */
    private fun isShown(block: Block, product: Product, offer: Offer, hasFaqs: Boolean, hasTestimonials: Boolean): Boolean =
        when (block.type.name) {
            SalesBlockTypes.OFFER -> false

            SalesBlockTypes.TESTIMONIALS -> hasTestimonials

            SalesBlockTypes.FAQ -> hasFaqs

            SalesBlockTypes.GUARANTEE -> offer.state != OfferState.FREE && (product.returnPeriodDays ?: 0) > 0

            SalesBlockTypes.PRICE -> offer.state != OfferState.COMING_SOON

            SalesBlockTypes.CTA -> offer.state != OfferState.COMING_SOON || offer.hasForm || offer.notice.isNotBlank() ||
                block.text.markdown.isNotBlank()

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
        isPriceInButton = state == OfferState.FOR_SALE && block?.parameter("buttonPrice") == "true",
        notification = if (state == OfferState.COMING_SOON) createNotification(product, block, placeholders) else null
    )

    private fun createNotification(product: Product, block: Block?, placeholders: Map<String, String>): ReleaseNotification? {
        val mailingGroupId = product.waitlistMailingGroupId?.takeIf { it.isNotBlank() } ?: return null
        val button = block?.parameter(SalesBlockTypes.NOTIFY_BUTTON) ?: return null
        return ReleaseNotification(
            mailingGroupId = mailingGroupId,
            button = Placeholders.replaceInText(button, placeholders),
            done = Placeholders.replaceInText(block.parameter(SalesBlockTypes.NOTIFY_DONE) ?: DEFAULT_NOTIFY_DONE, placeholders)
        )
    }

    private fun isInHero(block: Block): Boolean =
        block.type.name == GeneralBlockTypes.FACTS && block.parameter(GeneralBlockTypes.FACTS_LAYOUT) == GeneralBlockTypes.FACTS_IN_HERO

    /** The form is on the page only once, buttons in other places lead to it. */
    private fun findFormSection(blocks: List<Block>): Int? = FORM_PLACES
        .map { name -> blocks.indexOfLast { it.type.name == name } }
        .firstOrNull { it >= 0 }

    private companion object {
        const val DEFAULT_NOTIFY_DONE = "Děkuji. Poslal jsem vám e-mail. Klikněte prosím na odkaz v něm."
        val FORM_PLACES = listOf(SalesBlockTypes.CTA, SalesBlockTypes.PRICE, SalesBlockTypes.HERO)
    }
}
