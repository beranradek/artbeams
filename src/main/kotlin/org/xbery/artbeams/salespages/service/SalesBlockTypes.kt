package org.xbery.artbeams.salespages.service

import org.springframework.stereotype.Component
import org.xbery.artbeams.blocks.domain.BlockGroup
import org.xbery.artbeams.blocks.domain.BlockParameter
import org.xbery.artbeams.blocks.domain.BlockPlacement
import org.xbery.artbeams.blocks.domain.BlockType
import org.xbery.artbeams.blocks.service.BlockTypeProvider

/**
 * Blocks that can be used only on the page of a product.
 * @author Radek Beran
 */
@Component
class SalesBlockTypes : BlockTypeProvider {
    override val types: List<BlockType> = listOf(
        sale(
            OFFER,
            "Texts of the buttons and the notice or form before the release. It is not a section",
            BlockParameter.text("button"),
            BlockParameter.choice("buttonPrice", "true", "false"),
            // With this text, the notice before the release becomes a form for an e-mail address.
            BlockParameter.text(NOTIFY_BUTTON),
            BlockParameter.text(NOTIFY_DONE)
        ).copy(maxOccurrences = 1),
        // The item is a box with the price next to the photo.
        sale(
            HERO,
            "Beginning of the page with the main heading, photo and button",
            // Small line above the main heading, the name of the product when it is missing.
            BlockParameter.text("eyebrow"),
            BlockParameter.image("image"),
            BlockParameter.choice("layout", "side", "background"),
            BlockParameter.focus()
        ).copy(itemCount = 0..1, maxOccurrences = 1),
        sale("audience", "For whom the product is and for whom it is not").copy(itemCount = 2..2),
        sale("contents", "Contents or a sample of the product"),
        // The interval is the number of seconds after which the carousel shows the next page.
        // Two testimonials are next to each other only on a computer (blocks.css).
        sale(
            TESTIMONIALS,
            "Heading of testimonials, shown in pages or all in a grid. The testimonials are edited at the product",
            BlockParameter.choice("layout", "carousel", "grid"),
            BlockParameter.number("interval"),
            BlockParameter.choice("perPage", "2", "1"),
            BlockParameter.number("limit")
        ),
        sale(GUARANTEE, "Return of money, shown only for a product with a return period"),
        sale(PRICE, "Price with the button and a small note under it", BlockParameter.text(NOTE)).copy(maxOccurrences = 1),
        sale(FAQ, "Heading of questions. The questions are edited at the product").copy(maxOccurrences = 1),
        sale(CTA, "Last call with the button")
    )

    private fun sale(name: String, description: String, vararg parameters: BlockParameter) =
        BlockType(name, BlockGroup.SALE, BlockPlacement.PRODUCT_PAGE, description, parameters.toList())

    companion object {
        const val OFFER = "offer"
        const val HERO = "hero"
        const val GUARANTEE = "guarantee"
        const val PRICE = "price"
        const val TESTIMONIALS = "testimonials"
        const val FAQ = "faq"
        const val CTA = "cta"

        const val NOTIFY_BUTTON = "notifyButton"
        const val NOTIFY_DONE = "notifyDone"
        const val NOTE = "note"
    }
}
