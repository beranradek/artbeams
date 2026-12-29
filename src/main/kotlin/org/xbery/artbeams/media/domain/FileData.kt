package org.xbery.artbeams.media.domain

import org.springframework.http.MediaType

/**
 * File within media gallery.
 *
 * @author Radek Beran
 */
class FileData(
    val filename: String,
    val contentType: String,
    val size: Long,
    val data: ByteArray,
    val privateAccess: Boolean,
    val width: Int?,
    val height: Int?
) {
    fun withData(data: ByteArray): FileData = FileData(filename, contentType, size, data, privateAccess, width, height)

    fun getMediaType(): MediaType = if (this.contentType.isNotEmpty()) {
        if (this.contentType.contains("/")) {
            val parts = this.contentType.split("/")
            MediaType(parts[0], parts[1])
        } else {
            MediaType(this.contentType)
        }
    } else {
        MediaType.APPLICATION_OCTET_STREAM
    }
}
