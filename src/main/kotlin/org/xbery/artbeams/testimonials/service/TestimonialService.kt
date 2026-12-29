package org.xbery.artbeams.testimonials.service

import org.springframework.stereotype.Service
import org.xbery.artbeams.blocks.domain.ImageSources
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.context.OperationCtx
import org.xbery.artbeams.common.error.requireFound
import org.xbery.artbeams.testimonials.domain.EditedTestimonial
import org.xbery.artbeams.testimonials.domain.Testimonial
import org.xbery.artbeams.testimonials.repository.TestimonialRepository

/**
 * Texts of readers about products.
 * @author Radek Beran
 */
@Service
class TestimonialService(
    private val repository: TestimonialRepository
) {
    /** Testimonials for the public page of the product. */
    fun findPublished(productId: String): List<Testimonial> = repository.findPublishedByProduct(productId)

    fun findAll(productId: String): List<Testimonial> = repository.findByProduct(productId)

    /** Finds a testimonial of the given product, a testimonial of another product is not found. */
    fun requireTestimonial(productId: String, id: String): Testimonial =
        requireFound(repository.findById(id)?.takeIf { it.productId == productId }) { "Testimonial $id of product $productId was not found" }

    /** @return messages for the administrator, empty when the testimonial can be saved */
    fun validate(edited: EditedTestimonial): List<String> {
        val authorName = edited.authorName?.trim().orEmpty()
        val photo = edited.photo?.trim().orEmpty()
        return listOfNotNull(
            "Write the name of the author.".takeIf { authorName.isEmpty() },
            "The name of the author is longer than ${Testimonial.MAX_AUTHOR_NAME_LENGTH} characters."
                .takeIf { authorName.length > Testimonial.MAX_AUTHOR_NAME_LENGTH },
            "Write the text of the testimonial.".takeIf { edited.text.isNullOrBlank() },
            "The photo must be ${ImageSources.DESCRIPTION}.".takeIf { photo.isNotEmpty() && !ImageSources.isAllowed(photo) },
            "The path of the photo is longer than ${Testimonial.MAX_PHOTO_LENGTH} characters."
                .takeIf { photo.length > Testimonial.MAX_PHOTO_LENGTH },
            "Order must be a whole number.".takeIf { !edited.sortOrder.isNullOrBlank() && parseOrder(edited) == null }
        )
    }

    /** Saves a testimonial that passed [validate]. */
    fun save(productId: String, edited: EditedTestimonial, ctx: OperationCtx): Testimonial {
        val problems = validate(edited)
        require(problems.isEmpty()) { problems.joinToString(" ") }
        val isNew = edited.id.isNullOrEmpty() || edited.id == AssetAttributes.EMPTY_ID
        val common = if (isNew) AssetAttributes.EMPTY else requireTestimonial(productId, requireNotNull(edited.id)).common
        val testimonial = Testimonial(
            common = common.updatedWith(userId(ctx)),
            productId = productId,
            authorName = edited.authorName.orEmpty().trim(),
            text = edited.text.orEmpty().trim(),
            photo = edited.photo?.trim()?.ifEmpty { null },
            published = edited.published,
            sortOrder = parseOrder(edited) ?: 0
        )
        return if (isNew) repository.create(testimonial) else repository.update(testimonial)
    }

    fun setPublished(productId: String, id: String, published: Boolean, ctx: OperationCtx) {
        val testimonial = requireTestimonial(productId, id)
        repository.update(testimonial.copy(common = testimonial.common.updatedWith(userId(ctx)), published = published))
    }

    fun delete(productId: String, id: String): Boolean = repository.deleteById(requireTestimonial(productId, id).id)

    private fun parseOrder(edited: EditedTestimonial): Int? = edited.sortOrder?.trim()?.toIntOrNull()

    private fun userId(ctx: OperationCtx): String = ctx.loggedUser?.id ?: SYSTEM_USER

    private companion object {
        const val SYSTEM_USER = "SYSTEM"
    }
}
