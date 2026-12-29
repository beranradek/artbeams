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
        layout("band", BlockParameter.image("image"), BlockParameter.choice("height", "s", "m"), BlockParameter.focus()),
        layout("images", BlockParameter.choice("layout", "row", "wide")).copy(imageCount = 1..4),
        layout("cards", BlockParameter.choice("layout", "grid", "list")).copy(itemCount = 1..12),
        layout("checklist", BlockParameter.choice("columns", "1", "2")),
        layout("facts").copy(itemCount = 3..4),
        layout("author", BlockParameter.image("photo")),
        layout("promise", BlockParameter.image("photo"))
    )

    private fun layout(name: String, vararg parameters: BlockParameter) =
        BlockType(name, BlockGroup.LAYOUT, BlockPlacement.EVERYWHERE, parameters.toList())

    companion object {
        /** Also a text outside of all blocks. */
        val TEXT = BlockType("text", BlockGroup.CONTENT, BlockPlacement.EVERYWHERE, listOf(BlockParameter.choice("lead", "true", "false")))
    }
}
