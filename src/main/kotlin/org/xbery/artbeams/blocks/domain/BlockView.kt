package org.xbery.artbeams.blocks.domain

/** Value of the attribute `editor` of articles whose text is Markdown with blocks. */
const val BLOCKS_EDITOR = "blocks"

/**
 * Block prepared for a template. All HTML is already safe.
 *
 * @param tone background of the section, null for blocks that have their own
 * @param parameters only correct parameters
 * @param html text of the block without items
 */
data class BlockView(
    val type: String,
    val tone: String?,
    val parameters: Map<String, String>,
    val html: String,
    val items: List<BlockItemView>,
    val images: List<MarkdownImage>
)

/** @param title HTML of the title without an element around it */
data class BlockItemView(
    val title: String,
    val icon: String?,
    val html: String
)

/** Image written in Markdown. */
data class MarkdownImage(
    val source: String,
    val alt: String,
    val title: String?
)
