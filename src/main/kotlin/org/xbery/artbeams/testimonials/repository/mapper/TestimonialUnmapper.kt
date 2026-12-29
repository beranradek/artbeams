package org.xbery.artbeams.testimonials.repository.mapper

import org.jooq.RecordUnmapper
import org.springframework.stereotype.Component
import org.xbery.artbeams.jooq.schema.tables.records.TestimonialsRecord
import org.xbery.artbeams.testimonials.domain.Testimonial

/**
 * @author Radek Beran
 */
@Component
class TestimonialUnmapper : RecordUnmapper<Testimonial, TestimonialsRecord> {
    override fun unmap(source: Testimonial): TestimonialsRecord =
        TestimonialsRecord().apply {
            id = source.common.id
            created = source.common.created
            createdBy = source.common.createdBy
            modified = source.common.modified
            modifiedBy = source.common.modifiedBy
            productId = source.productId
            authorName = source.authorName
            text = source.text
            photo = source.photo
            published = source.published
            sortOrder = source.sortOrder
        }
}
