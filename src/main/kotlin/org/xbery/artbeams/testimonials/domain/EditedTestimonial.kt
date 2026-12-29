package org.xbery.artbeams.testimonials.domain

import org.xbery.artbeams.common.assets.domain.AssetAttributes

/**
 * Testimonial in the edit form. Empty fields of the form are null.
 * @author Radek Beran
 */
data class EditedTestimonial(
    val id: String?,
    val authorName: String?,
    val text: String?,
    val photo: String?,
    val published: Boolean,
    /** Text, because the form would change a number that is too large or has decimal places to another one without an error. */
    val sortOrder: String?
) {
    companion object {
        fun new(sortOrder: Int) = EditedTestimonial(AssetAttributes.EMPTY_ID, null, null, null, true, sortOrder.toString())
    }
}
