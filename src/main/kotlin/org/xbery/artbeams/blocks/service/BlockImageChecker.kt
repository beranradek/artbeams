package org.xbery.artbeams.blocks.service

import org.springframework.stereotype.Component
import org.springframework.web.util.UriUtils
import org.xbery.artbeams.blocks.domain.Block
import org.xbery.artbeams.blocks.domain.BlockDocument
import org.xbery.artbeams.blocks.domain.BlockProblem
import org.xbery.artbeams.blocks.domain.ImageSources
import org.xbery.artbeams.media.repository.MediaRepository

/**
 * Finds images that are used in a text, but do not exist.
 * @author Radek Beran
 */
@Component
class BlockImageChecker(
    private val strictMarkdown: StrictMarkdown,
    private val mediaRepository: MediaRepository
) {
    fun findMissing(document: BlockDocument): List<BlockProblem> {
        val images = document.blocks.flatMap { findImages(it, document.linkDefinitions) }.filter { ImageSources.isAllowed(it.source) }
        val mediaNames = images.mapNotNull { it.mediaName }.toSet()
        val existingNames = mediaRepository.findExistingNames(mediaNames)
        return images
            .filterNot { image -> image.mediaName?.let { it in existingNames } ?: isStatic(image.path) }
            .map { BlockProblem.warning(it.line, "Image ${it.path} does not exist.") }
            .distinct()
    }

    private fun findImages(block: Block, linkDefinitions: String): List<UsedImage> {
        val fromParameters = block.parameters.values
            .filter { it.startsWith("/") }
            .map { UsedImage(it, block.line) }
        val fromText = (listOf(block.text) + block.items.map { it.text }).flatMap { part ->
            val lines = part.markdown.lines()
            strictMarkdown.findImages(part.markdown, linkDefinitions).map { image ->
                // Reason: an image with a link definition has its address on another line, then the beginning of the text is shown.
                UsedImage(image.source, part.line + lines.indexOfFirst { image.source in it }.coerceAtLeast(0))
            }
        }
        return fromParameters + fromText
    }

    private fun isStatic(path: String): Boolean = javaClass.getResource(path) != null

    private class UsedImage(
        val source: String,
        val line: Int
    ) {
        val path: String = decode(source.substringBefore('#').substringBefore('?'))
        val mediaName: String? = if (path.startsWith(MEDIA_PATH)) path.removePrefix(MEDIA_PATH) else null

        private fun decode(path: String): String = try {
            UriUtils.decode(path, Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            path
        }
    }

    private companion object {
        const val MEDIA_PATH = "/media/"
    }
}
