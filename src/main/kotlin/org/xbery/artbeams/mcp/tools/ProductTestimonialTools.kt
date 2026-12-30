package org.xbery.artbeams.mcp.tools

import org.springframework.stereotype.Component
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.mcp.access.domain.McpScope
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.server.AdminRequests
import org.xbery.artbeams.mcp.server.ChangeResult
import org.xbery.artbeams.mcp.server.ChangeTool
import org.xbery.artbeams.mcp.server.ChangedObject
import org.xbery.artbeams.mcp.server.McpTool
import org.xbery.artbeams.mcp.server.McpToolGroup
import org.xbery.artbeams.mcp.server.ReadTool
import org.xbery.artbeams.mcp.server.ToolCall
import org.xbery.artbeams.mcp.server.ToolInput
import org.xbery.artbeams.mcp.server.ToolInputException
import org.xbery.artbeams.products.repository.ProductRepository
import org.xbery.artbeams.testimonials.domain.EditedTestimonial
import org.xbery.artbeams.testimonials.domain.Testimonial
import org.xbery.artbeams.testimonials.service.TestimonialService

/**
 * Texts of readers about products.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class ProductTestimonialTools(
    private val testimonialService: TestimonialService,
    private val productRepository: ProductRepository
) : McpToolGroup {
    override val tools: List<McpTool> = listOf(
        ReadTool(
            "product_testimonial_list",
            "List testimonials of a product",
            "Lists texts of readers about the product, also those that are not published.",
            McpScope.PRODUCTS_READ,
            AdminRequests.TESTIMONIALS,
            ToolInput { id("product_id", "Id of the product.") }
        ) { call -> mapOf("records" to testimonialService.findAll(productIdOf(call)).map(::toDetail)) },
        ChangeTool(
            "product_testimonial_create",
            "Add a testimonial",
            "Adds a text of a real reader. The text must be word for word from the reader, never write one yourself. " +
                "It is not public unless published is true.",
            McpScope.PRODUCTS_WRITE,
            AdminRequests.TESTIMONIAL_SAVE,
            ToolInput {
                id("product_id", "Id of the product.")
                attributes(isNew = true)
            }
        ) { call ->
            val productId = productIdOf(call)
            val order = (testimonialService.findAll(productId).maxOfOrNull { it.sortOrder } ?: 0) + 1
            save(productId, EditedTestimonial.new(order).copy(published = false), call, ActionType.CONTENT_CREATED)
        },
        ChangeTool(
            "product_testimonial_update",
            "Change a testimonial",
            "Changes the given attributes, others stay. A change of a published testimonial is public at once and there is no history. " +
                "The text must stay word for word from the reader.",
            McpScope.PRODUCTS_WRITE,
            AdminRequests.TESTIMONIAL_SAVE,
            ToolInput {
                id("product_id", "Id of the product.")
                id("id", "Id of the testimonial from product_testimonial_list.")
                attributes(isNew = false)
            }
        ) { call ->
            val productId = productIdOf(call)
            val current = testimonialService.requireTestimonial(productId, call.arguments.requireString("id"))
            save(productId, current.toEdited(), call, ActionType.CONTENT_UPDATED)
        }
    )

    private fun ToolInput.attributes(isNew: Boolean) {
        string("author_name", "Name of the reader as it is shown.", Testimonial.MAX_AUTHOR_NAME_LENGTH, required = isNew)
        string("text", "Plain text.", MAX_TEXT_LENGTH, required = isNew)
        string("photo", "Path of the photo, for example /media/jana.jpg.", Testimonial.MAX_PHOTO_LENGTH, nullable = true)
        boolean("published", "Whether the testimonial is public.")
        integer("sort_order", "Order on the page, the smallest is first. Default is after the last one.", 0, MAX_ORDER)
    }

    private fun save(productId: String, current: EditedTestimonial, call: ToolCall, action: ActionType): ChangeResult {
        val edited = with(call.arguments) {
            current.copy(
                authorName = string("author_name", current.authorName.orEmpty()),
                text = string("text", current.text.orEmpty()),
                photo = optional("photo", current.photo),
                published = boolean("published", current.published),
                sortOrder = optionalInt("sort_order", current.sortOrder?.toIntOrNull())?.toString()
            )
        }
        val problems = testimonialService.validate(edited)
        if (problems.isNotEmpty()) throw ToolInputException(problems.joinToString(" "))
        val saved = testimonialService.save(productId, edited, call.ctx)
        return ChangeResult(ChangedObject(action, EntityType.TESTIMONIAL, saved.id), toDetail(saved))
    }

    private fun productIdOf(call: ToolCall): String = productRepository.requireById(call.arguments.requireString("product_id")).id

    private fun toDetail(testimonial: Testimonial): Map<String, Any?> = mapOf(
        "id" to testimonial.id,
        "author_name" to testimonial.authorName,
        "text" to testimonial.text,
        "photo" to testimonial.photo,
        "published" to testimonial.published,
        "sort_order" to testimonial.sortOrder
    )

    private companion object {
        const val MAX_TEXT_LENGTH = 10_000
        const val MAX_ORDER = 10_000
    }
}
