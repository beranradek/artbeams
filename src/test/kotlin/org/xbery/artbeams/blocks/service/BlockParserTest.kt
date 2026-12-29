package org.xbery.artbeams.blocks.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.xbery.artbeams.blocks.domain.BlockDocument
import org.xbery.artbeams.salespages.service.SalesBlockTypes

class BlockParserTest :
    StringSpec({
        val parser = BlockParser(BlockTypeRegistry(listOf(GeneralBlockTypes(), SalesBlockTypes())))

        fun BlockDocument.names() = blocks.map { it.type.name }

        fun BlockDocument.errors() = problems.map { "${it.line}: ${it.message.substringBefore('.')}" }

        "text is divided to blocks with parameters, items and line numbers" {
            val document = parser.parse(
                """
                Úvod

                ::: cards layout="list" tone="tint"
                ## Nadpis

                ### První {icon=sun}
                Text první

                ### Druhý

                - a
                - b
                :::
                ::: cta
                :::
                """.trimIndent()
            )

            document.problems.shouldBeEmpty()
            document.names() shouldBe listOf("text", "cards", "cta")
            document.blocks.map { it.line } shouldBe listOf(1, 3, 14)
            val cards = document.blocks[1]
            cards.parameters shouldBe mapOf("layout" to "list", "tone" to "tint")
            cards.text.markdown shouldBe "## Nadpis"
            cards.text.line shouldBe 4
            cards.items.map { it.title.markdown to it.icon } shouldBe listOf("První" to "sun", "Druhý" to null)
            cards.items.map { it.text.markdown } shouldBe listOf("Text první", "- a\n- b")
            cards.items.map { it.text.line } shouldBe listOf(7, 11)
        }

        "ordinary Markdown is one text block" {
            val document = parser.parse("# Nadpis\r\n\r\nText\r\n")

            document.names() shouldBe listOf("text")
            document.blocks
                .single()
                .text.markdown shouldBe "# Nadpis\n\nText"
            document.problems.shouldBeEmpty()
        }

        "empty text has no blocks" { listOf("", " \n\n").forEach { parser.parse(it).blocks.shouldBeEmpty() } }

        "marks of blocks and items inside a code block are code" {
            val document = parser.parse("::: cards\n### A\n```\n:::\n### x\n::: hero\n```\n### B\n:::")

            document.problems.shouldBeEmpty()
            document.blocks
                .single()
                .items
                .map { it.text.markdown } shouldBe listOf("```\n:::\n### x\n::: hero\n```", "")
        }

        "definitions of links work in all blocks and do not change line numbers" {
            val document = parser.parse("::: text\n[A][a]\n:::\n\n[a]: https://a.cz \"Titulek\"\n\n[b]: /b\n::: wrong")

            document.linkDefinitions.lines().toSet() shouldBe setOf("[a]: https://a.cz \"Titulek\"", "[b]: /b")
            document.names() shouldBe listOf("text", "text")
            document.problems.first().line shouldBe 8
        }

        "Markdown decides what is a definition" {
            parser.parse("::: text\n[a]: /x\n\"titulek\"\n:::").linkDefinitions shouldBe "[a]: /x\n\"titulek\""
            parser.parse("::: text\n```\n[a]: /x\n```\n:::").linkDefinitions shouldBe ""
            listOf("[a]: https://cs.wikipedia.org/wiki/X) y", "[ ]: x", "[a]: <x>y").forEach {
                val document = parser.parse("::: text\n$it\n:::")
                document.linkDefinitions shouldBe ""
                document.blocks
                    .single()
                    .text.markdown shouldBe it
            }
        }

        "titles of items" {
            fun item(line: String) = parser
                .parse("::: cards\n$line\n:::")
                .blocks
                .single()
                .items
                .single()

            item("### A ###").title.markdown shouldBe "A"
            item("### C#").title.markdown shouldBe "C#"
            item("###\t1. Krok {icon=sun} ").let { it.title.markdown to it.iconName } shouldBe ("1. Krok" to "sun")
            item("### A {icon=sun} b").let { it.title.markdown to it.iconName } shouldBe ("A {icon=sun} b" to null)
            item("### A {icon=}").let { it.iconName to it.icon } shouldBe ("" to null)
        }

        "marks of blocks can have spaces around, also those that are not visible" {
            val document = parser.parse(" ::: cta\nA\n  :::\u00A0\n:::\u00A0text\nB\n::: ")

            document.problems.shouldBeEmpty()
            document.names() shouldBe listOf("cta", "text")
        }

        "line that looks like a definition inside a paragraph stays there" {
            parser
                .parse("Text\n[a]: https://a.cz")
                .blocks
                .single()
                .text.markdown shouldBe "Text\n[a]: https://a.cz"
        }

        "mistakes are reported with a line and no text is lost" {
            mapOf(
                "::: text\nA" to "1: Block \"text\" is not closed",
                "::: text\nA\n::: cta\n:::" to "1: Block \"text\" is not closed",
                "A\n:::" to "2: The line ::: closes a block, but no block is open here",
                "::: card\nA\n:::" to "1: Unknown block \"card\"",
                "::: text color=\"red\"\nA\n:::" to "1: Block \"text\" has no parameter \"color\"",
                "::: text lead=true\nA\n:::" to "1: Write parameters as name=\"value\"",
                "::: text lead=\"true\" lead=\"false\"\nA\n:::" to "1: Parameter \"lead\" is written twice",
                "```\nA" to "1: The code block is not closed"
            ).forEach { (text, expected) ->
                val document = parser.parse(text)
                document.errors() shouldBe listOf(expected)
                document.blocks
                    .first()
                    .text.markdown shouldContain "A"
            }
        }

        "incorrect value of a parameter is not used" {
            val block = parser.parse("::: band image=\"https://evil.cz/a.png\" height=\"s\"\n:::").blocks.single()

            block.parameter("image") shouldBe null
            block.parameter("height") shouldBe "s"
        }

        "current sleep page is divided to 15 blocks without a problem" {
            val text = checkNotNull(javaClass.getResource("/salespages/sleep-ebook.md")).readText()
            val document = parser.parse(text)

            document.problems.shouldBeEmpty()
            document.blocks shouldHaveSize 15
            document.names().distinct() shouldBe
                listOf("offer", "hero", "band", "text", "images", "cards", "checklist", "testimonials", "faq", "author", "cta")
        }

        "space that does not break is a space also after the name of a block" {
            val document = parser.parse("::: text\u00A0lead=\"true\"\nA\n:::")

            document.problems.shouldBeEmpty()
            document.blocks.single().parameter("lead") shouldBe "true"
        }
    })
