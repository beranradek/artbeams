package org.xbery.artbeams.common.markdown

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import org.xbery.artbeams.common.error.InvalidInputException

class MarkdownConverterTest {
    private val converter = MarkdownConverter()

    @Test
    fun `converts markdown table to html table`() {
        val html = converter.markdownToHtml("| A | B |\n| --- | --- |\n| 1 | 2 |\n")
        html shouldContain "<table>"
        html shouldContain "<th>A</th>"
        html shouldContain "<td>2</td>"
    }

    @Test
    fun `applies css class attribute to text box paragraph`() {
        val html = converter.markdownToHtml("Some text\n{.text-box}\n")
        html shouldContain "class=\"text-box\""
    }

    @Test
    fun `keeps image alignment anchor and title`() {
        val html = converter.markdownToHtml("![Alt](/media/a.jpg#left \"Title\")")
        html shouldContain "src=\"/media/a.jpg#left\""
        html shouldContain "title=\"Title\""
    }

    @Test
    fun `refuses a text that is nested too deep`() {
        listOf(
            ">".repeat(20_000) + " x",
            "- ".repeat(20_000) + "x",
            (0..150).joinToString("\n") { "  ".repeat(it) + "- a" },
            "![".repeat(5_000) + "a" + "](/media/a)".repeat(5_000)
        ).forEach { text ->
            shouldThrow<InvalidInputException> { converter.markdownToHtml(text) }.message shouldContain "nested too deep"
        }
    }

    @Test
    fun `accepts nesting of an ordinary text`() {
        val html = converter.markdownToHtml((0..20).joinToString("\n") { "  ".repeat(it) + "- a" } + "\n\n" + "> ".repeat(20) + "quote")
        Regex("<ul>").findAll(html).count() shouldBe 21
        Regex("<blockquote>").findAll(html).count() shouldBe 20
    }

    @Test
    fun `does not render table for plain pipes without separator row`() {
        converter.markdownToHtml("a | b") shouldNotContain "<table>"
    }
}
