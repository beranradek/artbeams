package org.xbery.artbeams.blocks.service

import org.springframework.stereotype.Component
import org.xbery.artbeams.blocks.domain.Block
import org.xbery.artbeams.blocks.domain.BlockItemView
import org.xbery.artbeams.blocks.domain.BlockView
import org.xbery.artbeams.blocks.domain.MarkdownImage
import org.xbery.artbeams.blocks.domain.MarkdownPart

/**
 * Prepares blocks for templates. It never fails because of the text, mistakes are left out or printed as text.
 * @author Radek Beran
 */
@Component
class BlockRenderer(
    private val strictMarkdown: StrictMarkdown
) {
    /**
     * @param blocks blocks that will be shown, the background of sections alternates in their order
     * @param placeholders values of placeholders; empty when placeholders are an ordinary text
     * @param isToneAlternating false when all sections are white, only the author can choose another background
     */
    fun render(
        blocks: List<Block>,
        linkDefinitions: String,
        placeholders: Map<String, String> = emptyMap(),
        isToneAlternating: Boolean = true
    ): List<BlockView> {
        var isTint = true
        return blocks.map { block ->
            val tone = if (block.type.name in WITHOUT_TONE) {
                null
            } else {
                (block.parameter("tone") ?: if (isTint || !isToneAlternating) WHITE else TINT).also { isTint = it == TINT }
            }
            BlockView(
                type = block.type.name,
                tone = tone,
                parameters = block.parameters.keys
                    .mapNotNull { name -> block.parameter(name)?.let { name to Placeholders.replaceInText(it, placeholders) } }
                    .toMap(),
                html = html(block.text, linkDefinitions, placeholders),
                items = block.items.map {
                    BlockItemView(
                        title = Placeholders.replace(strictMarkdown.toInlineHtml(it.title.markdown, linkDefinitions), placeholders),
                        icon = it.icon,
                        html = html(it.text, linkDefinitions, placeholders)
                    )
                },
                images = if (block.type.imageCount == null) emptyList() else images(block, linkDefinitions, placeholders),
                imagesIntro = if (block.type.imageCount == null) "" else html(block.text.divideByImages().first, linkDefinitions, placeholders)
            )
        }
    }

    private fun images(block: Block, linkDefinitions: String, placeholders: Map<String, String>): List<MarkdownImage> =
        strictMarkdown.findImages(block.text.markdown, linkDefinitions).map { image ->
            image.copy(
                alt = Placeholders.replaceInText(image.alt, placeholders),
                title = image.title?.let { Placeholders.replaceInText(it, placeholders) }
            )
        }

    private fun html(part: MarkdownPart, linkDefinitions: String, placeholders: Map<String, String>): String =
        if (part.markdown.isBlank()) "" else Placeholders.replace(strictMarkdown.toHtml(part.markdown, linkDefinitions), placeholders)

    private companion object {
        const val WHITE = "white"
        const val TINT = "tint"

        /** They have a photo from edge to edge. */
        val WITHOUT_TONE = setOf("band")
    }
}
