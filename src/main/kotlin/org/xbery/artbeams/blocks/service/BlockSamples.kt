package org.xbery.artbeams.blocks.service

import org.springframework.stereotype.Component
import org.xbery.artbeams.blocks.domain.BlockGroup
import org.xbery.artbeams.blocks.domain.BlockPlacement
import org.xbery.artbeams.blocks.domain.BlockType

/**
 * Sample of a block that the author inserts to a text and changes.
 *
 * @param isForProduct whether the block can be used only on the page of a product
 * @param parameters names of parameters with a description of their values
 * @param text Markdown of the whole block
 */
data class BlockSample(
    val name: String,
    val group: BlockGroup,
    val isForProduct: Boolean,
    val description: String,
    val parameters: Map<String, String>,
    val text: String
)

/**
 * Samples of all blocks for the editor and its help. The text of a sample is in the file `blocks/samples/<name>.md`.
 * @author Radek Beran
 */
@Component
class BlockSamples(
    registry: BlockTypeRegistry
) {
    val samples: List<BlockSample> = registry.types.map { type ->
        BlockSample(
            name = type.name,
            group = type.group,
            isForProduct = type.placement == BlockPlacement.PRODUCT_PAGE,
            description = type.description,
            parameters = type.allParameters.associate { it.name to it.expected },
            text = read(type)
        )
    }

    private fun read(type: BlockType): String =
        checkNotNull(javaClass.getResource("/blocks/samples/${type.name}.md")) { "Block ${type.name} has no sample" }.readText().trim()
}
