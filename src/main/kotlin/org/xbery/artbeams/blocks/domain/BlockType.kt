package org.xbery.artbeams.blocks.domain

/** Where a block can be used. */
enum class BlockPlacement { EVERYWHERE, PRODUCT_PAGE }

/** Group of the block in the menu of the editor. */
enum class BlockGroup { CONTENT, LAYOUT, SALE }

/**
 * Kind of a block: its name in the text, parameters and rules of its content. It describes the block for the parser, validator and editor.
 *
 * @param description what the block is for, shown to the author of the text
 * @param itemCount allowed number of items; null when the content is not divided to items
 * @param imageCount allowed number of images; null when the content is not only a set of images
 * @param maxOccurrences how many times the block can be in one text
 *
 * @author Radek Beran
 */
data class BlockType(
    val name: String,
    val group: BlockGroup,
    val placement: BlockPlacement,
    val description: String,
    val parameters: List<BlockParameter> = emptyList(),
    val itemCount: IntRange? = null,
    val imageCount: IntRange? = null,
    val maxOccurrences: Int = Int.MAX_VALUE
) {
    val allParameters: List<BlockParameter> = parameters + COMMON_PARAMETERS
    val hasItems: Boolean get() = itemCount != null

    companion object {
        private val COMMON_PARAMETERS = listOf(BlockParameter.choice("tone", "white", "tint"), BlockParameter.anchor("id"))
    }
}

/**
 * Parameter on the opening line of a block.
 *
 * @param values allowed values; empty when they are not a fixed list
 * @param expected description of the correct value for the author of the text
 * @param isValid check of a value
 */
class BlockParameter private constructor(
    val name: String,
    val values: List<String>,
    val expected: String,
    val isValid: (String) -> Boolean
) {
    companion object {
        private val ANCHOR = Regex("[a-z][a-z0-9-]{0,63}")
        private const val MAX_NUMBER = 100
        private const val MAX_TEXT_LENGTH = 100

        fun choice(name: String, vararg values: String) =
            BlockParameter(name, values.toList(), "one of: ${values.joinToString(", ")}") { it in values }

        fun image(name: String) = BlockParameter(name, emptyList(), ImageSources.DESCRIPTION, ImageSources::isAllowed)

        fun anchor(name: String) = BlockParameter(name, emptyList(), "small letters without accents, digits and hyphens", ANCHOR::matches)

        fun number(name: String) =
            BlockParameter(name, emptyList(), "a number from 1 to $MAX_NUMBER") { value -> value.toIntOrNull()?.let { it in 1..MAX_NUMBER } ?: false }

        fun text(name: String) =
            BlockParameter(name, emptyList(), "a text up to $MAX_TEXT_LENGTH characters") { it.isNotBlank() && it.length <= MAX_TEXT_LENGTH }

        /** Part of a photo that stays visible when it is cropped. */
        fun focus() = choice("focus", "center", "top", "bottom", "left", "right")
    }
}
