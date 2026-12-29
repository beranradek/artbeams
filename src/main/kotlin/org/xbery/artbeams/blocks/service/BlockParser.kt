package org.xbery.artbeams.blocks.service

import org.springframework.stereotype.Component
import org.xbery.artbeams.blocks.domain.Block
import org.xbery.artbeams.blocks.domain.BlockDocument
import org.xbery.artbeams.blocks.domain.BlockItem
import org.xbery.artbeams.blocks.domain.BlockProblem
import org.xbery.artbeams.blocks.domain.BlockType
import org.xbery.artbeams.blocks.domain.MarkdownPart

/**
 * Divides a text to blocks. A block starts with a line `::: name parameter="value"` and ends with a line `:::`.
 * A text outside of blocks is a block of the type `text`, so ordinary Markdown is a correct text too.
 *
 * The parser never fails and never loses a text: a block with a mistake is reported and its content is kept.
 *
 * @author Radek Beran
 */
@Component
class BlockParser(
    private val registry: BlockTypeRegistry
) {
    fun parse(text: String): BlockDocument = Parsing(text.replace("\r\n", "\n").replace('\r', '\n').split('\n')).run()

    private inner class Parsing(
        private val lines: List<String>
    ) {
        private val blocks = mutableListOf<Block>()
        private val problems = mutableListOf<BlockProblem>()
        private val outerDefinitions = mutableListOf<String>()
        private val content = mutableListOf<String>()
        private val fence = CodeFence()
        private var opened: Opening? = null
        private var contentLine = 1
        private var fenceLine = 0

        fun run(): BlockDocument {
            lines.forEachIndexed { index, line -> process(line, index + 1) }
            if (fence.isOpen) problems += BlockProblem.error(fenceLine, "The code block is not closed. Add a line ``` after it.")
            opened?.let { reportNotClosed(it) }
            finishBlock(lines.size + 1)
            val parts = blocks.flatMap { block -> listOf(block.text) + block.items.map { it.text } }
            val definitions = parts.flatMap { LinkDefinitions.find(it.markdown).definitions } + outerDefinitions
            return BlockDocument(blocks, definitions.joinToString("\n"), problems)
        }

        private fun process(line: String, number: Int) {
            val wasInCode = fence.isOpen
            fence.accept(line)
            if (!wasInCode && fence.isOpen) fenceLine = number
            val opening = if (wasInCode) null else OPENING.matchEntire(line)
            when {
                opening != null -> {
                    opened?.let { reportNotClosed(it) }
                    finishBlock(number + 1)
                    opened = open(opening.groupValues[1], opening.groupValues[2], number)
                }

                !wasInCode && CLOSING.matches(line) -> {
                    if (opened == null) problems += BlockProblem.error(number, "The line ::: closes a block, but no block is open here.")
                    finishBlock(number + 1)
                }

                else -> {
                    content += line
                }
            }
        }

        private fun open(name: String, parameters: String, line: Int): Opening {
            val type = registry.find(name)
            if (type == null) {
                problems += BlockProblem.error(line, "Unknown block \"$name\". Known blocks: ${registry.types.joinToString(", ") { it.name }}.")
            }
            return Opening(name, type ?: GeneralBlockTypes.TEXT, line, if (type == null) emptyMap() else readParameters(type, parameters, line))
        }

        private fun readParameters(type: BlockType, text: String, line: Int): Map<String, String> {
            val result = mutableMapOf<String, String>()
            PARAMETER.findAll(text).forEach {
                val (name, value) = it.destructured
                when {
                    type.allParameters.none { parameter -> parameter.name == name } -> {
                        val known = type.allParameters.joinToString(", ") { parameter -> parameter.name }
                        problems += BlockProblem.error(line, "Block \"${type.name}\" has no parameter \"$name\". Known parameters: $known.")
                    }

                    result.put(name, value) != null -> {
                        problems += BlockProblem.error(line, "Parameter \"$name\" is written twice.")
                    }
                }
            }
            val rest = PARAMETER.replace(text, "").trim()
            if (rest.isNotEmpty()) problems += BlockProblem.error(line, "Write parameters as name=\"value\". This is not clear: $rest")
            return result
        }

        private fun reportNotClosed(opening: Opening) {
            problems += BlockProblem.error(opening.line, "Block \"${opening.name}\" is not closed. Add a line ::: after it.")
        }

        private fun finishBlock(nextLine: Int) {
            val opening = opened
            val definitions = if (opening == null) LinkDefinitions.find(content.joinToString("\n")) else null
            if (definitions?.isOnlyDefinitions == true) {
                // Reason: definitions between blocks print nothing, so they must not make an empty section.
                outerDefinitions += definitions.definitions
            } else if (opening != null || content.any { it.isNotBlank() }) {
                val type = opening?.type ?: GeneralBlockTypes.TEXT
                val (text, items) = if (type.hasItems) divideToItems(content, contentLine) else part(content, contentLine) to emptyList()
                blocks += Block(type, opening?.line ?: text.line, opening?.parameters.orEmpty(), text, items)
            }
            opened = null
            content.clear()
            contentLine = nextLine
        }
    }

    private fun divideToItems(lines: List<String>, firstLine: Int): Pair<MarkdownPart, List<BlockItem>> {
        val fence = CodeFence()
        val starts = lines.indices.filter { index ->
            val wasInCode = fence.isOpen
            fence.accept(lines[index])
            !wasInCode && isItemHeading(lines[index])
        }
        val items = starts.mapIndexed { order, start ->
            val end = starts.getOrNull(order + 1) ?: lines.size
            val (title, icon) = readItemHeading(lines[start])
            BlockItem(MarkdownPart(title, firstLine + start), icon, part(lines.subList(start + 1, end), firstLine + start + 1))
        }
        return part(lines.subList(0, starts.firstOrNull() ?: lines.size), firstLine) to items
    }

    private fun isItemHeading(line: String): Boolean = line.startsWith("$ITEM_MARK ") || line.startsWith("$ITEM_MARK\t")

    /** @return title and name of the icon */
    private fun readItemHeading(line: String): Pair<String, String?> {
        val content = line.removePrefix(ITEM_MARK).trim()
        val iconStart = content.lastIndexOf(ICON_MARK)
        val hasIcon = iconStart >= 0 && content.indexOf('}', iconStart) == content.length - 1
        return if (hasIcon) {
            withoutClosingMark(content.take(iconStart).trimEnd()) to content.substring(iconStart + ICON_MARK.length, content.length - 1)
        } else {
            withoutClosingMark(content) to null
        }
    }

    /** A heading in Markdown can end with the same mark, `### Title ###`. */
    private fun withoutClosingMark(title: String): String {
        val text = title.trimEnd('#')
        return if (text.isEmpty() || text.last().isWhitespace()) text.trimEnd() else title
    }

    private fun part(lines: List<String>, firstLine: Int): MarkdownPart {
        val blankCount = lines.takeWhile { it.isBlank() }.size
        return if (blankCount == lines.size) {
            MarkdownPart("", firstLine)
        } else {
            MarkdownPart(lines.drop(blankCount).joinToString("\n").trimEnd(), firstLine + blankCount)
        }
    }

    private class Opening(
        val name: String,
        val type: BlockType,
        val line: Int,
        val parameters: Map<String, String>
    )

    /** Marks of blocks inside a code block are a part of the code. */
    private class CodeFence {
        private var mark: String? = null
        val isOpen: Boolean get() = mark != null

        fun accept(line: String) {
            val current = mark
            if (current == null) {
                mark = FENCE.find(line)?.let { it.groupValues[1] }
            } else if (FENCE_END
                    .matchEntire(line)
                    ?.groupValues
                    ?.get(1)
                    ?.startsWith(current) == true
            ) {
                mark = null
            }
        }
    }

    private companion object {
        val OPENING = Regex(" {0,3}:::[ \\t\\u00A0]*([^\\s\\u00A0:][^\\s\\u00A0]*)(.*)")
        val CLOSING = Regex(" {0,3}:::[ \\t\\u00A0]*")
        val PARAMETER = Regex("(?<=^|[\\s\\u00A0])([A-Za-z]+)=\"([^\"]*)\"(?=[\\s\\u00A0]|$)")
        const val ITEM_MARK = "###"
        const val ICON_MARK = "{icon="

        // Reason: a line with ``` and another ` is inline code, not the start of a code block.
        val FENCE = Regex("^ {0,3}(`{3,}(?=[^`]*$)|~{3,})")
        val FENCE_END = Regex(" {0,3}(`{3,}|~{3,})[ \\t]*")
    }
}
