package org.xbery.artbeams.blocks.service

import org.springframework.stereotype.Component
import org.xbery.artbeams.blocks.domain.BlockGroup
import org.xbery.artbeams.blocks.domain.BlockParameter
import org.xbery.artbeams.blocks.domain.BlockPlacement
import org.xbery.artbeams.blocks.domain.BlockType

/** Adds kinds of blocks. Other features add their own kinds by their own component, the general code does not know them. */
interface BlockTypeProvider {
    val types: List<BlockType>
}

/** All kinds of blocks. */
@Component
class BlockTypeRegistry(
    providers: List<BlockTypeProvider>
) {
    val types: List<BlockType> = providers.flatMap { it.types }.sortedBy { it.group }
    private val byName: Map<String, BlockType> = types.associateBy { it.name }

    init {
        require(byName.size == types.size) { "Names of blocks must be unique: ${types.map { it.name }}" }
    }

    fun find(name: String): BlockType? = byName[name]
}

/** Blocks that can be used in any article. */
@Component
class GeneralBlockTypes : BlockTypeProvider {
    override val types: List<BlockType> = listOf(
        TEXT,
        layout(
            "band",
            "Photo from edge to edge with a short text over it",
            BlockParameter.image("image"),
            BlockParameter.choice("height", "s", "m"),
            // The photo stays in its place while the page scrolls, only on a computer (blocks.css).
            BlockParameter.choice("effect", "none", "fixed"),
            BlockParameter.focus()
        ),
        // Photos with a gallery open in a large view. Pages of a document have it without the parameter, their text is too small in the row.
        layout(
            IMAGES,
            "1 to 6 photos next to each other, a heading and a text can be above them. A click on a photo with gallery=\"true\" opens a large view",
            BlockParameter.choice("layout", "row", "wide", "pages"),
            BlockParameter.choice("gallery", "true", "false")
        ).copy(imageCount = 1..6),
        layout("cards", "Cards with a heading, an icon and a text", BlockParameter.choice("layout", "grid", "list")).copy(itemCount = 1..12),
        layout("checklist", "List with check marks", BlockParameter.choice("columns", "1", "2")),
        layout(
            FACTS,
            "3 or 4 short facts: a strip, one small line (inline), or a small line under the button of the block hero (hero)",
            BlockParameter.choice(FACTS_LAYOUT, "strip", "inline", FACTS_IN_HERO)
        ).copy(itemCount = 3..4),
        layout("author", "Text about the author with a photo", BlockParameter.image("photo")),
        layout("promise", "Personal promise with a photo", BlockParameter.image("photo"))
    )

    private fun layout(name: String, description: String, vararg parameters: BlockParameter) =
        BlockType(name, BlockGroup.LAYOUT, BlockPlacement.EVERYWHERE, description, parameters.toList())

    companion object {
        const val IMAGES = "images"
        const val FACTS = "facts"
        const val FACTS_LAYOUT = "layout"
        const val FACTS_IN_HERO = "hero"

        /** Also a text outside of all blocks. */
        val TEXT = BlockType(
            "text",
            BlockGroup.CONTENT,
            BlockPlacement.EVERYWHERE,
            "Ordinary text, with lead=\"true\" in larger letters",
            listOf(BlockParameter.choice("lead", "true", "false"))
        )
    }
}
