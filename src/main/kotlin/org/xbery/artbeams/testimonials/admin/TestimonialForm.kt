package org.xbery.artbeams.testimonials.admin

import net.formio.Field
import net.formio.FormMapping
import net.formio.Forms
import org.xbery.artbeams.common.form.FormUtils
import org.xbery.artbeams.testimonials.domain.EditedTestimonial

/**
 * @author Radek Beran
 */
object TestimonialForm {
    val definition: FormMapping<EditedTestimonial> =
        Forms
            .basic(EditedTestimonial::class.java, "testimonial")
            .field<String?>("id", Field.HIDDEN)
            .field<String?>("authorName", Field.TEXT)
            .field<String?>("text", Field.TEXT_AREA)
            .field<String?>("photo", Field.TEXT)
            .field<Boolean>("published", Field.CHECK_BOX)
            .field<String?>("sortOrder", Field.TEXT)
            .build(FormUtils.CZ_CONFIG)
}
