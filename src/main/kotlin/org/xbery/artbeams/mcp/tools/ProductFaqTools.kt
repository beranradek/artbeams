package org.xbery.artbeams.mcp.tools

import org.springframework.stereotype.Component
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.faq.domain.FaqEntityType
import org.xbery.artbeams.faq.domain.FaqEntry
import org.xbery.artbeams.faq.service.FaqService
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
 * Questions and answers of products. Those of articles and of the homepage are not reachable.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class ProductFaqTools(
    private val faqService: FaqService,
    private val productRepository: ProductRepository,
    private val activeContentGuard: ActiveContentGuard
) : McpToolGroup {
    override val tools: List<McpTool> = listOf(
        ReadTool(
            "product_faq_list",
            "List questions of a product",
            "Lists frequently asked questions of the product with answers.",
            McpScope.PRODUCTS_READ,
            AdminRequests.FAQS,
            ToolInput { id("product_id", "Id of the product.") }
        ) { call -> mapOf("records" to findAll(call).map(::toDetail)) },
        ChangeTool(
            "product_faq_create",
            "Add a question of a product",
            "Adds a question with an answer to the product page. It is public at once.",
            McpScope.PRODUCTS_WRITE,
            AdminRequests.FAQ_ADD,
            ToolInput {
                id("product_id", "Id of the product.")
                attributes(isNew = true)
            }
        ) { call ->
            val existing = findAll(call)
            val question = call.arguments.requireString("question").trim()
            val answer = call.arguments.requireString("answer").trim()
            requireSafe(null, question, answer)
            val order = call.arguments.int("sort_order", (existing.maxOfOrNull { it.sortOrder } ?: 0) + 1)
            val productId = call.arguments.requireString("product_id")
            toResult(ActionType.CONTENT_CREATED, faqService.create(call.ctx, FaqEntityType.PRODUCT, productId, question, answer, order))
        },
        ChangeTool(
            "product_faq_update",
            "Change a question of a product",
            "Changes the given attributes of a question, others stay. The change is public at once and there is no history.",
            McpScope.PRODUCTS_WRITE,
            AdminRequests.FAQ_UPDATE,
            ToolInput {
                id("product_id", "Id of the product.")
                id("id", "Id of the question from product_faq_list.")
                attributes(isNew = false)
            }
        ) { call ->
            val current =
                findAll(call).find { it.id == call.arguments.requireString("id") } ?: throw ToolInputException("The product has no such question")
            val question = call.arguments.string("question", current.question).trim()
            val answer = call.arguments.string("answer", current.answer).trim()
            requireSafe(current, question, answer)
            val saved = faqService.update(call.ctx, current.id, question, answer, call.arguments.int("sort_order", current.sortOrder))
            toResult(ActionType.CONTENT_UPDATED, saved)
        }
    )

    private fun ToolInput.attributes(isNew: Boolean) {
        string("question", "Question.", MAX_QUESTION_LENGTH, required = isNew)
        string("answer", "Answer.", MAX_ANSWER_LENGTH, required = isNew)
        integer("sort_order", "Order on the page, the smallest is first. Default is after the last one.", 0, MAX_ORDER)
    }

    private fun findAll(call: ToolCall): List<FaqEntry> =
        faqService.findByEntity(FaqEntityType.PRODUCT, productRepository.requireById(call.arguments.requireString("product_id")).id)

    private fun requireSafe(current: FaqEntry?, question: String, answer: String) {
        activeContentGuard.requireNoNewActiveContent(current?.question.orEmpty(), question)
        activeContentGuard.requireNoNewActiveContent(current?.answer.orEmpty(), answer)
    }

    private fun toResult(action: ActionType, saved: FaqEntry) = ChangeResult(ChangedObject(action, EntityType.FAQ, saved.id), toDetail(saved))

    private fun toDetail(entry: FaqEntry): Map<String, Any?> =
        mapOf("id" to entry.id, "question" to entry.question, "answer" to entry.answer, "sort_order" to entry.sortOrder)

    private companion object {
        const val MAX_QUESTION_LENGTH = 500
        const val MAX_ANSWER_LENGTH = 10_000
        const val MAX_ORDER = 10_000
    }
}
