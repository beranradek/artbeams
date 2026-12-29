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
        sale(OFFER, BlockParameter.text("button"), BlockParameter.choice("buttonPrice", "true", "false")).copy(maxOccurrences = 1),
        // The item is a box with the price next to the photo.
        sale(HERO, BlockParameter.image("image"), BlockParameter.choice("layout", "side", "background"), BlockParameter.focus())
            .copy(itemCount = 0..1, maxOccurrences = 1),
        sale("audience").copy(itemCount = 2..2),
        sale("contents"),
        sale(TESTIMONIALS, BlockParameter.number("limit")),
        sale(GUARANTEE),
        sale(PRICE).copy(maxOccurrences = 1),
        sale(FAQ).copy(maxOccurrences = 1),
        sale(CTA)
    )

    private fun sale(name: String, vararg parameters: BlockParameter) =
        BlockType(name, BlockGroup.SALE, BlockPlacement.PRODUCT_PAGE, parameters.toList())

    companion object {
        const val OFFER = "offer"
        const val HERO = "hero"
        const val GUARANTEE = "guarantee"
        const val PRICE = "price"
        const val TESTIMONIALS = "testimonials"
        const val FAQ = "faq"
        const val CTA = "cta"
    }
}
