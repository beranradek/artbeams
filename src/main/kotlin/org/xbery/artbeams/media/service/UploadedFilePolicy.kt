package org.xbery.artbeams.media.service

import org.xbery.artbeams.common.file.FileNames
import org.xbery.artbeams.media.domain.ImageFormat

/**
 * Rules for files from a source that is not trusted as an administrator is, for example an AI agent: only pictures and PDF,
 * recognised by their content. HTML or SVG in the media gallery could run scripts in the name of the website.
 * @author Radek Beran
 */
object UploadedFilePolicy {
    const val MAX_FILE_SIZE = 4 * 1024 * 1024

    /** A decoded pixel needs 4 bytes of memory, and a resize needs more of them. */
    const val MAX_PIXELS = 12_500_000L
    const val MAX_CONVERTED_PIXELS = 4_000_000L
    const val PDF_CONTENT_TYPE = "application/pdf"
    private val FILE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")

    private val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private const val WEBP_MARK_POSITION = 8

    private val EXTENSIONS = mapOf(
        ImageFormat.JPG.contentType to setOf("jpg", "jpeg"),
        ImageFormat.PNG.contentType to setOf("png"),
        ImageFormat.GIF.contentType to setOf("gif"),
        ImageFormat.WEBP.contentType to setOf("webp"),
        PDF_CONTENT_TYPE to setOf("pdf")
    )

    /** @return content type of the file. Throws [IllegalArgumentException] with a message for the user when the file is not allowed. */
    fun requireAllowed(filename: String, data: ByteArray): String {
        requireName(filename)
        require(data.size <= MAX_FILE_SIZE) { "The file is larger than ${MAX_FILE_SIZE / 1024 / 1024} MB" }
        val contentType = requireNotNull(findContentType(data)) { "Only JPEG, PNG, GIF, WebP and PDF files are allowed" }
        val extensions = EXTENSIONS.getValue(contentType)
        require(
            FileNames.getExtension(filename)?.lowercase() in extensions
        ) { "The file is $contentType, its name must end with .${extensions.first()}" }
        if (contentType != PDF_CONTENT_TYPE) requireReasonableImage(data, contentType)
        return contentType
    }

    fun requireName(filename: String) = require(FILE_NAME.matches(filename)) {
        "The file name can have only letters without accents, digits, dots, hyphens and underscores (at most 100)"
    }

    /** Reason: the whole picture is decoded, and a resize needs several copies of it. An enlarged one could need much more. */
    fun requireConvertible(data: ByteArray, contentType: String, targetWidth: Int?) {
        val image = requireNotNull(ImageDimensions.read(data, contentType)) { "The image cannot be read" }
        require(image.width.toLong() * image.height <= MAX_CONVERTED_PIXELS) {
            "Only an image up to ${MAX_CONVERTED_PIXELS / 1_000_000} megapixels can be converted, make it smaller before the upload"
        }
        require(targetWidth == null || targetWidth <= image.width) {
            "The image is ${image.width} pixels wide, it cannot be enlarged to $targetWidth pixels"
        }
    }

    private fun requireReasonableImage(data: ByteArray, contentType: String) {
        val dimensions = try {
            ImageDimensions.read(data, contentType)
        } catch (_: Exception) {
            null
        }
        requireNotNull(dimensions) { "The image cannot be read" }
        require(dimensions.width.toLong() * dimensions.height <= MAX_PIXELS) {
            "The image has more than 12 megapixels, make it smaller"
        }
    }

    private fun findContentType(data: ByteArray): String? = when {
        data.startsWith(JPEG) -> ImageFormat.JPG.contentType
        data.startsWith(PNG) -> ImageFormat.PNG.contentType
        data.startsWith("GIF87a".toByteArray()) || data.startsWith("GIF89a".toByteArray()) -> ImageFormat.GIF.contentType
        data.startsWith("RIFF".toByteArray()) && data.startsWith("WEBP".toByteArray(), WEBP_MARK_POSITION) -> ImageFormat.WEBP.contentType
        data.startsWith("%PDF-".toByteArray()) -> PDF_CONTENT_TYPE
        else -> null
    }

    private fun ByteArray.startsWith(prefix: ByteArray, position: Int = 0): Boolean =
        size >= position + prefix.size && prefix.indices.all { this[position + it] == prefix[it] }
}
