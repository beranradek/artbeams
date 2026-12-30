package org.xbery.artbeams.media.service

import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.webp.WebpDirectory
import org.xbery.artbeams.media.domain.ImageFormat
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

/**
 * Width and height of an image in pixels.
 * @author Radek Beran
 */
data class ImageDimensions(
    val width: Int,
    val height: Int
) {
    companion object {
        /** Reads only the header of the image. Reason: a decoded photo of 12 megapixels needs about 48 MB of memory. */
        fun read(image: ByteArray, contentType: String): ImageDimensions? =
            if (contentType == ImageFormat.WEBP.contentType) readWebp(image) else readOther(image)

        private fun readWebp(image: ByteArray): ImageDimensions? = ImageMetadataReader
            .readMetadata(ByteArrayInputStream(image))
            .getFirstDirectoryOfType(WebpDirectory::class.java)
            ?.let { ImageDimensions(it.getInt(WebpDirectory.TAG_IMAGE_WIDTH), it.getInt(WebpDirectory.TAG_IMAGE_HEIGHT)) }

        private fun readOther(image: ByteArray): ImageDimensions? = ImageIO.createImageInputStream(ByteArrayInputStream(image)).use { stream ->
            val reader = ImageIO.getImageReaders(stream).asSequence().firstOrNull() ?: return null
            try {
                reader.setInput(stream, true, true)
                ImageDimensions(reader.getWidth(0), reader.getHeight(0))
            } finally {
                reader.dispose()
            }
        }
    }
}
