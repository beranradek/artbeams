package org.xbery.artbeams.mcp.server

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import java.math.BigDecimal

class ToolInputTest :
    StringSpec({
        val input = ToolInput {
            string("title", "Title", 5, required = true)
            string("slug", "Slug", 20, pattern = SLUG)
            string("image", "Image", 10, nullable = true)
            string("editor", "Editor", 10, values = listOf("markdown", "html"))
            integer("days", "Days", 0, 10, nullable = true)
            price("price", "Price")
            boolean("draft", "Draft")
            time("from", "From.")
            strings("ids", "Ids", 3, maxItems = 2)
            objects("steps", "Steps", required = false, ToolInput { id("template_id", "Id") })
        }

        "valid arguments pass" {
            input
                .findErrors(
                    mapOf(
                        "title" to "žluť",
                        "slug" to "a-1",
                        "image" to null,
                        "editor" to "html",
                        "days" to 10,
                        "price" to BigDecimal("99.90"),
                        "draft" to true,
                        "ids" to listOf("a", "b"),
                        "steps" to listOf(mapOf("template_id" to "t1"))
                    )
                ).shouldBeEmpty()
        }

        "usual forms of a price pass" {
            listOf(0, 249, 1e5, BigDecimal("1E+2"), BigDecimal("99.9000"), 0.01).forEach {
                withClue(it) { input.findErrors(mapOf("title" to "a", "price" to it)).shouldBeEmpty() }
            }
        }

        "each mistake is described" {
            fun error(name: String, value: Any?) = input.findErrors(mapOf("title" to "a", name to value))
            input.findErrors(emptyMap()) shouldContainExactly listOf("arguments.title is required")
            error("title", "") shouldContainExactly listOf("arguments.title must not be empty")
            error("title", "123456") shouldContainExactly listOf("arguments.title can have at most 5 characters")
            error("title", null) shouldContainExactly listOf("arguments.title must be string")
            listOf("a\u0001", "a\u000C", "a\uFFFE").forEach {
                error("title", it) shouldContainExactly listOf("arguments.title has a control character")
            }
            error("title", "a\r\n\tb").shouldBeEmpty()
            error("slug", "a-1\nb") shouldContainExactly listOf("arguments.slug must match $SLUG")
            error("editor", "blocks") shouldContainExactly listOf("arguments.editor must be one of markdown, html")
            error("days", 1.5) shouldContainExactly listOf("arguments.days must be integer or null")
            error("days", 11) shouldContainExactly listOf("arguments.days can be at most 10")
            error("price", -1) shouldContainExactly listOf("arguments.price must be at least 0")
            error("price", BigDecimal("1.001")) shouldContainExactly listOf("arguments.price must be a multiple of 0.01")
            // Reason: the database driver would write all the decimal places, which takes minutes.
            error("price", BigDecimal("1e-99999999")) shouldContainExactly listOf("arguments.price must be a multiple of 0.01")
            error("draft", "true") shouldContainExactly listOf("arguments.draft must be boolean")
            error("ids", listOf("a", "b", "c")) shouldContainExactly listOf("arguments.ids can have at most 2 items")
            error("ids", listOf(1)) shouldContainExactly listOf("arguments.ids[0] must be string")
            error("steps", listOf(mapOf("x" to 1))) shouldContainExactly
                listOf("arguments.steps[0].template_id is required", "arguments.steps[0].x is not known")
            error("unknown", 1) shouldContainExactly listOf("arguments.unknown is not known")
        }

        "a missing argument keeps the value, null or an empty text clears it" {
            val arguments = ToolArguments(mapOf("image" to null, "subtitle" to " ", "title" to "T", "price" to 0.1))
            arguments.optional("image", "old.jpg") shouldBe null
            arguments.optional("subtitle", "old") shouldBe null
            arguments.optional("other", "old") shouldBe "old"
            arguments.string("title", "old") shouldBe "T"
            arguments.optionalPrice("price", null) shouldBe BigDecimal("0.1")
            arguments.optionalPrice("other", BigDecimal.ONE) shouldBe BigDecimal.ONE
            shouldThrow<ToolInputException> { arguments.requireString("subtitle") }
            shouldThrow<ToolInputException> { arguments.optionalTime("title", null) }
        }

        "the schema of an empty input allows nothing" {
            withClue("arguments") { ToolInput {}.findErrors(mapOf("a" to 1)) shouldContainExactly listOf("arguments.a is not known") }
        }
    }) {
    private companion object {
        const val SLUG = "^[a-z0-9]+(-[a-z0-9]+)*$"
    }
}
