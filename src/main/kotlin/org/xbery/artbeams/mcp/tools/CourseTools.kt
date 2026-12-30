package org.xbery.artbeams.mcp.tools

import org.springframework.stereotype.Component
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.courses.admin.EditedCourse
import org.xbery.artbeams.courses.domain.Course
import org.xbery.artbeams.courses.repository.CourseRepository
import org.xbery.artbeams.courses.service.CourseService
import org.xbery.artbeams.mcp.access.domain.McpScope
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.server.ActiveContentGuard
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

/**
 * Courses. Modules are only read, texts of lessons are articles with the id of the course.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class CourseTools(
    private val courseService: CourseService,
    private val courseRepository: CourseRepository,
    private val productRepository: ProductRepository,
    private val activeContentGuard: ActiveContentGuard
) : McpToolGroup {
    override val tools: List<McpTool> = listOf(
        ReadTool(
            "course_list",
            "List courses",
            "Lists courses with all attributes, modules and ids of products that give access to the course.",
            McpScope.COURSES_READ,
            AdminRequests.COURSES,
            ToolInput {}
        ) { mapOf("records" to courseService.findAllForAdmin().map(::toDetail)) },
        ChangeTool(
            "course_create",
            "Create a course",
            "Creates a course without modules. Customers of the products in product_ids see it at once.",
            McpScope.COURSES_WRITE,
            AdminRequests.COURSE_SAVE,
            ToolInput { attributes(isNew = true) }
        ) { call -> save(EditedCourse(AssetAttributes.EMPTY_ID, null, null, null, null, null, null, null), call, ActionType.CONTENT_CREATED) },
        ChangeTool(
            "course_update",
            "Change a course",
            "Changes the given attributes, others stay. The change is visible at once and there is no history.",
            McpScope.COURSES_WRITE,
            AdminRequests.COURSE_SAVE,
            ToolInput {
                id("id", "Id of the course.")
                attributes(isNew = false)
            }
        ) { call -> save(toEdited(courseRepository.requireById(call.arguments.requireString("id"))), call, ActionType.CONTENT_UPDATED) }
    )

    private fun ToolInput.attributes(isNew: Boolean) {
        string("slug", "Last part of the URL. A change breaks existing links.", MAX_TITLE_LENGTH, required = isNew, pattern = SLUG_PATTERN)
        string("title", "Title.", MAX_TITLE_LENGTH, required = isNew)
        string("subtitle", "Subtitle.", MAX_SUBTITLE_LENGTH, nullable = true)
        string("listing_image", "File name of the image for lists.", MAX_TITLE_LENGTH, nullable = true)
        string("image", "File name of the image for the page of the course.", MAX_TITLE_LENGTH, nullable = true)
        string("perex", "Short introduction.", MAX_PEREX_LENGTH, nullable = true)
        strings("product_ids", "Ids of all products whose customers have access to the course.", ToolInput.MAX_ID_LENGTH)
    }

    private fun save(current: EditedCourse, call: ToolCall, action: ActionType): ChangeResult {
        val currentProducts = splitIds(current.productIds)
        val productIds = call.arguments.strings("product_ids", currentProducts)
        val unknown = (productIds - currentProducts.toSet()).filter { productRepository.findById(it) == null }
        if (unknown.isNotEmpty()) throw ToolInputException("Unknown product_ids: ${unknown.joinToString(", ")}")
        val edited = with(call.arguments) {
            current.copy(
                slug = string("slug", current.slug.orEmpty()),
                title = string("title", current.title.orEmpty()),
                subtitle = optional("subtitle", current.subtitle),
                listingImage = optional("listing_image", current.listingImage),
                image = optional("image", current.image),
                perex = optional("perex", current.perex),
                productIds = productIds.joinToString(",")
            )
        }
        if (edited.slug != current.slug && courseService.findBySlug(edited.slug.orEmpty()) != null) {
            throw ToolInputException("Another course has the slug ${edited.slug}")
        }
        activeContentGuard.requireNoNewActiveContent(current.perex.orEmpty(), edited.perex.orEmpty())
        val saved = checkNotNull(courseService.saveCourse(edited, call.ctx)) { "The course was not saved" }
        return ChangeResult(ChangedObject(action, EntityType.COURSE, saved.id), toDetail(courseRepository.requireById(saved.id)))
    }

    private fun toEdited(course: Course) = EditedCourse(
        course.id,
        course.slug,
        course.title,
        course.subtitle,
        course.listingImage,
        course.image,
        course.perex,
        courseRepository.findProductIdsForCourse(course.id).joinToString(",")
    )

    private fun splitIds(ids: String?): List<String> = ids?.split(",")?.filter { it.isNotBlank() }.orEmpty()

    private fun toDetail(course: Course): Map<String, Any?> = mapOf(
        "id" to course.id,
        "slug" to course.slug,
        "title" to course.title,
        "subtitle" to course.subtitle,
        "listing_image" to course.listingImage,
        "image" to course.image,
        "perex" to course.perex,
        "product_ids" to courseRepository.findProductIdsForCourse(course.id),
        "modules" to course.modules.map { mapOf("id" to it.id, "title" to it.title) }
    )

    private companion object {
        const val MAX_TITLE_LENGTH = 128
        const val MAX_SUBTITLE_LENGTH = 256
        const val MAX_PEREX_LENGTH = 4000
    }
}
