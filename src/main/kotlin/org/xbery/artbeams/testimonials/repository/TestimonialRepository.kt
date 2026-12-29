package org.xbery.artbeams.testimonials.repository

import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.Field
import org.jooq.Table
import org.springframework.stereotype.Repository
import org.xbery.artbeams.common.repository.AbstractMappingRepository
import org.xbery.artbeams.jooq.schema.tables.records.TestimonialsRecord
import org.xbery.artbeams.jooq.schema.tables.references.TESTIMONIALS
import org.xbery.artbeams.testimonials.domain.Testimonial
import org.xbery.artbeams.testimonials.repository.mapper.TestimonialMapper
import org.xbery.artbeams.testimonials.repository.mapper.TestimonialUnmapper

/**
 * @author Radek Beran
 */
@Repository
class TestimonialRepository(
    override val dsl: DSLContext,
    override val mapper: TestimonialMapper,
    override val unmapper: TestimonialUnmapper
) : AbstractMappingRepository<Testimonial, TestimonialsRecord>(dsl, mapper, unmapper) {
    override val table: Table<TestimonialsRecord> = TESTIMONIALS
    override val idField: Field<String?> = TESTIMONIALS.ID

    fun findByProduct(productId: String): List<Testimonial> = findSorted(TESTIMONIALS.PRODUCT_ID.eq(productId))

    fun findPublishedByProduct(productId: String): List<Testimonial> =
        findSorted(TESTIMONIALS.PRODUCT_ID.eq(productId).and(TESTIMONIALS.PUBLISHED.isTrue))

    private fun findSorted(condition: Condition): List<Testimonial> =
        dsl
            .selectFrom(table)
            .where(condition)
            .orderBy(TESTIMONIALS.SORT_ORDER.asc(), TESTIMONIALS.CREATED.asc())
            .fetch(mapper)
}
