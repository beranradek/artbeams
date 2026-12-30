package org.xbery.artbeams.blocks.service

import org.springframework.stereotype.Component
import org.xbery.artbeams.blocks.domain.Block
import org.xbery.artbeams.blocks.domain.BlockDocument
import org.xbery.artbeams.blocks.domain.BlockItem
import org.xbery.artbeams.blocks.domain.BlockPlacement
import org.xbery.artbeams.blocks.domain.BlockProblem
import org.xbery.artbeams.blocks.domain.MarkdownPart

/**
 * Checks a text with blocks before it is saved.
 * @author Radek Beran
 */
@Component
class BlockValidator(
    private val strictMarkdown: StrictMarkdown
) {
    /**
     * @param placement EVERYWHERE for an ordinary article, PRODUCT_PAGE for the page of a product
     * @param placeholders names of placeholders that work in this text; null when placeholders are an ordinary text here
     * @return problems from the first line to the last
     */
    fun validate(document: BlockDocument, placement: BlockPlacement, placeholders: Set<String>? = null): List<BlockProblem> {
        val problems = document.problems +
            validateOccurrences(document.blocks) +
            document.blocks.flatMap { block ->
                validatePlacement(block, placement) +
                    validateParameters(block, placeholders) +
                    validateItems(block) +
                    validateImageCount(block, document.linkDefinitions) +
                    strictMarkdown.validate(block.text, document.linkDefinitions) +
                    block.items.flatMap {
                        strictMarkdown.validateInline(it.title, document.linkDefinitions) + strictMarkdown.validate(it.text, document.linkDefinitions)
                    } +
                    block.parts().flatMap { validateLines(it, placeholders) }
            }
        return problems.distinct().sortedBy { it.line }
    }

    private fun validateOccurrences(blocks: List<Block>): List<BlockProblem> = blocks
        .groupBy { it.type }
        .flatMap { (type, sameBlocks) ->
            sameBlocks
                .drop(
                    type.maxOccurrences
                ).map { BlockProblem.error(it.line, "Block \"${type.name}\" can be in the text only ${type.maxOccurrences}x.") }
        }

    private fun validatePlacement(block: Block, placement: BlockPlacement): List<BlockProblem> =
        if (block.type.placement == BlockPlacement.PRODUCT_PAGE && placement != BlockPlacement.PRODUCT_PAGE) {
            listOf(BlockProblem.error(block.line, "Block \"${block.type.name}\" can be used only on the page of a product."))
        } else {
            emptyList()
        }

    private fun validateParameters(block: Block, placeholders: Set<String>?): List<BlockProblem> = block.parameters.flatMap { (name, value) ->
        val parameter = block.type.allParameters.first { it.name == name }
        if (parameter.isValid(value)) {
            validateLine(value, block.line, placeholders)
        } else {
            listOf(BlockProblem.error(block.line, "Parameter $name=\"$value\" is not correct, use ${parameter.expected}."))
        }
    }

    private fun validateItems(block: Block): List<BlockProblem> {
        val allowedCount = block.type.itemCount ?: return emptyList()
        val icons = block.items.filter { it.iconName != null && it.icon == null }.map {
            BlockProblem.error(it.title.line, "Unknown icon \"${it.iconName}\". Known icons: ${BlockItem.ICONS.joinToString(", ")}.")
        }
        val count = if (block.items.size in allowedCount) {
            emptyList()
        } else {
            listOf(
                BlockProblem.error(
                    block.line,
                    "Block \"${block.type.name}\" needs ${allowedCount.describe()} items (### heading and a text), it has ${block.items.size}."
                )
            )
        }
        // Reason: in one small line there is a place only for the headings.
        val texts = if (block.type.name == GeneralBlockTypes.FACTS && block.parameter(GeneralBlockTypes.FACTS_LAYOUT) in SMALL_FACTS) {
            block.items.filter { it.text.markdown.isNotBlank() }.map {
                BlockProblem.warning(it.text.line, "Facts in one line show only their headings, this text is left out.")
            }
        } else {
            emptyList()
        }
        return count + icons + texts
    }

    private fun validateImageCount(block: Block, linkDefinitions: String): List<BlockProblem> {
        val allowedCount = block.type.imageCount ?: return emptyList()
        val count = strictMarkdown.findImages(block.text.markdown, linkDefinitions).size
        return when {
            count !in allowedCount -> {
                listOf(BlockProblem.error(block.line, "Block \"${block.type.name}\" needs ${allowedCount.describe()} images, it has $count."))
            }

            strictMarkdown.hasTextBesideImages(
                block.text
                    .divideByImages()
                    .second.markdown,
                linkDefinitions
            ) -> {
                listOf(
                    BlockProblem.warning(
                        block.line,
                        "Block \"${block.type.name}\" shows a text only above the images, the text beside or under them is left out."
                    )
                )
            }

            else -> {
                emptyList()
            }
        }
    }

    private fun validateLines(part: MarkdownPart, placeholders: Set<String>?): List<BlockProblem> =
        part.markdown.lines().flatMapIndexed { index, line -> validateLine(line, part.line + index, placeholders) }

    private fun validateLine(text: String, line: Int, placeholders: Set<String>?): List<BlockProblem> {
        val unknown = if (placeholders == null) emptyList() else Placeholders.findNames(text).filter { it !in placeholders }
        val unfinished = if (UNFINISHED_MARK in text) listOf(BlockProblem.warning(line, "This text is not finished: ${text.trim()}")) else emptyList()
        return unfinished + unknown.map {
            BlockProblem.error(line, "Unknown data {{$it}}. Known data: ${placeholders.orEmpty().joinToString(", ") { name -> "{{$name}}" }}.")
        }
    }

    private fun Block.parts(): List<MarkdownPart> = listOf(text) + items.flatMap { listOf(it.title, it.text) }

    private fun IntRange.describe(): String = if (first == last) "$first" else "$first to $last"

    companion object {
        /** Beginning of a mark in sample texts that the author has to replace. */
        const val UNFINISHED_MARK = "[Doplňte"
        private val SMALL_FACTS = setOf("inline", GeneralBlockTypes.FACTS_IN_HERO)
    }
}
