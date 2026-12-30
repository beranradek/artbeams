package org.xbery.artbeams.blocks.domain

/**
 * Text of an article divided to blocks.
 *
 * @param linkDefinitions Markdown definitions of links ("[name]: address"), they work in all blocks
 * @param problems mistakes in the syntax of blocks
 *
 * @author Radek Beran
 */
data class BlockDocument(
    val blocks: List<Block>,
    val linkDefinitions: String,
    val problems: List<BlockProblem>
)

/**
 * @param line number of the opening line in the whole text
 * @param parameters known parameters, also with an incorrect value (see [parameter])
 * @param text Markdown of the block, without items
 */
data class Block(
    val type: BlockType,
    val line: Int,
    val parameters: Map<String, String>,
    val text: MarkdownPart,
    val items: List<BlockItem> = emptyList()
) {
    /** Returns the value of the parameter, or null when it is missing or incorrect. An incorrect value must never get to a page. */
    fun parameter(name: String): String? = parameters[name]?.takeIf { value -> type.allParameters.any { it.name == name && it.isValid(value) } }
}

/** Part of a block that starts with a heading of level 3, for example one card. */
data class BlockItem(
    val title: MarkdownPart,
    val iconName: String?,
    val text: MarkdownPart
) {
    /** Name of an existing icon. */
    val icon: String? get() = iconName?.takeIf { it in ICONS }

    companion object {
        /** Icons of the public icon sprite that can be used in texts. */
        val ICONS = setOf("check", "check-circle", "clock", "envelope", "heart", "info-circle", "moon", "sun")
    }
}

/** Markdown with the number of its first line in the whole text. */
data class MarkdownPart(
    val markdown: String,
    val line: Int
) {
    /** @return lines above the first line with an image, and the rest */
    fun divideByImages(): Pair<MarkdownPart, MarkdownPart> {
        val lines = markdown.lines()
        val intro = lines.takeWhile { IMAGE_MARK !in it }
        return MarkdownPart(intro.joinToString("\n"), line) to MarkdownPart(lines.drop(intro.size).joinToString("\n"), line + intro.size)
    }

    private companion object {
        const val IMAGE_MARK = "!["
    }
}

data class BlockProblem(
    val line: Int,
    val severity: Severity,
    val message: String
) {
    enum class Severity {
        /** The text must not be saved. */
        ERROR,

        /** The text can be saved, but it is probably not complete. */
        WARNING
    }

    companion object {
        fun error(line: Int, message: String) = BlockProblem(line, Severity.ERROR, message)

        fun warning(line: Int, message: String) = BlockProblem(line, Severity.WARNING, message)
    }
}
