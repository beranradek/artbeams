package org.xbery.artbeams.salespages.service

import org.springframework.stereotype.Component
import org.xbery.artbeams.blocks.domain.Block
import org.xbery.artbeams.blocks.domain.BlockDocument
import org.xbery.artbeams.blocks.domain.BlockPlacement
import org.xbery.artbeams.blocks.domain.BlockProblem
import org.xbery.artbeams.blocks.domain.MarkdownPart
import org.xbery.artbeams.blocks.service.BlockValidator
import org.xbery.artbeams.blocks.service.GeneralBlockTypes
import org.xbery.artbeams.blocks.service.StrictMarkdown

/**
 * Checks the text of the page of a product.
 * @author Radek Beran
 */
@Component
class SalesPageValidator(
    private val blockValidator: BlockValidator,
    private val strictMarkdown: StrictMarkdown
) {
    fun validate(document: BlockDocument): List<BlockProblem> {
        val general = blockValidator.validate(document, BlockPlacement.PRODUCT_PAGE, SalesPlaceholders.NAMES)
        return (
            general + validateMissing(document.blocks) + validateFactsInHero(document.blocks) + document.blocks.flatMap(::validateHeadings) +
                document.blocks.flatMap(::validateData)
        ).sortedBy { it.line }
    }

    private fun validateMissing(blocks: List<Block>): List<BlockProblem> = RECOMMENDED
        .filterKeys { name -> blocks.none { it.type.name == name } }
        .map { (name, reason) -> BlockProblem.warning(1, "The page has no block \"$name\". $reason") }

    private fun validateFactsInHero(blocks: List<Block>): List<BlockProblem> {
        val facts = blocks.filter {
            it.type.name == GeneralBlockTypes.FACTS && it.parameter(GeneralBlockTypes.FACTS_LAYOUT) == GeneralBlockTypes.FACTS_IN_HERO
        }
        return if (blocks.none { it.type.name == SalesBlockTypes.HERO }) {
            facts.map { BlockProblem.warning(it.line, "The page has no block hero, so the facts stay on their place.") }
        } else {
            val lost = facts.take(1).filter { it.text.markdown.isNotBlank() || it.parameter("id") != null }.map {
                BlockProblem.warning(it.line, "Facts in the block hero show only their items, the text above them and the id are left out.")
            }
            lost + facts.drop(1).map { BlockProblem.warning(it.line, "Only the first facts are in the block hero, these stay on their place.") }
        }
    }

    /** The page has one main heading, it is in the block hero. */
    private fun validateHeadings(block: Block): List<BlockProblem> {
        val mainHeadings = (listOf(block.text) + block.items.map { it.text }).flatMap(strictMarkdown::findMainHeadings)
        return when {
            block.type.name != SalesBlockTypes.HERO -> {
                mainHeadings.map { BlockProblem.warning(it, "The main heading (# ...) should be only in the block hero. Use ## here.") }
            }

            mainHeadings.isEmpty() -> {
                listOf(BlockProblem.warning(block.line, "The block hero has no main heading (# ...)."))
            }

            else -> {
                mainHeadings.drop(1).map { BlockProblem.warning(it, "The page should have only one main heading (# ...).") }
            }
        }
    }

    /** A price or number of days written by hand stays old after a change of the product. */
    private fun validateData(block: Block): List<BlockProblem> {
        val itemParts = block.items.flatMap { listOf(it.title, it.text) }
        val parts = when (block.type.name) {
            SalesBlockTypes.GUARANTEE, SalesBlockTypes.PRICE -> itemParts + block.text
            SalesBlockTypes.HERO -> itemParts
            else -> emptyList()
        }
        val note = block.parameters[SalesBlockTypes.NOTE]?.let { MarkdownPart(it, block.line) }
        return (parts + listOfNotNull(note)).flatMap { part ->
            part.markdown.lines().withIndex().filter { DATA_BY_HAND.containsMatchIn(it.value) }.map {
                BlockProblem.warning(
                    part.line + it.index,
                    "Use {{returnDays}} or {{price}} instead of a number, so it is always the same as in the product."
                )
            }
        }
    }

    private companion object {
        val RECOMMENDED = mapOf(
            SalesBlockTypes.OFFER to "Visitors will not see a text before the release.",
            SalesBlockTypes.CTA to "It repeats the purchase button at the end of the page."
        )
        val DATA_BY_HAND = Regex("\\d[\\s\\u00A0\\u202F]*(Kč|dn[íůyi]|den)(?!\\p{L})", RegexOption.IGNORE_CASE)
    }
}
