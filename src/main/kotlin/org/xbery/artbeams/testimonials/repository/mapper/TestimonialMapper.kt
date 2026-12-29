package org.xbery.artbeams.testimonials.repository.mapper

import org.jooq.RecordMapper
import org.springframework.stereotype.Component
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.jooq.schema.tables.records.TestimonialsRecord
import org.xbery.artbeams.testimonials.domain.Testimonial

/**
 * @author Radek Beran
 */
@Component
class TestimonialMapper : RecordMapper<TestimonialsRecord, Testimonial> {
    override fun map(record: TestimonialsRecord): Testimonial =
        Testimonial(
            common = AssetAttributes(
                id = requireNotNull(record.id),
                created = requireNotNull(record.created),
                createdBy = requireNotNull(record.createdBy),
                modified = requireNotNull(record.modified),
                modifiedBy = requireNotNull(record.modifiedBy)
            ),
            productId = requireNotNull(record.productId),
            authorName = requireNotNull(record.authorName),
            text = requireNotNull(record.text),
            photo = record.photo,
            published = requireNotNull(record.published),
            sortOrder = requireNotNull(record.sortOrder)
        )
}
