package org.xbery.artbeams.testimonials.domain

import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.repository.IdentifiedEntity

/**
 * Text of a real reader about a product. The text is plain and it is shown word for word.
 * @property photo path of the photo of the author, for example `/media/jana.jpg`
 * @author Radek Beran
 */
data class Testimonial(
    val common: AssetAttributes,
    val productId: String,
    val authorName: String,
    val text: String,
    val photo: String?,
    val published: Boolean,
    val sortOrder: Int
) : IdentifiedEntity {
    override val id: String get() = common.id

    fun toEdited() = EditedTestimonial(id, authorName, text, photo, published, sortOrder.toString())

    companion object {
        const val MAX_AUTHOR_NAME_LENGTH = 128
        const val MAX_PHOTO_LENGTH = 255
    }
}
