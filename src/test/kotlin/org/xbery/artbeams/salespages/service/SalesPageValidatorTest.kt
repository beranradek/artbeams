package org.xbery.artbeams.salespages.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.xbery.artbeams.blocks.domain.BlockItem
import org.xbery.artbeams.blocks.domain.BlockPlacement
import org.xbery.artbeams.blocks.domain.BlockProblem
import org.xbery.artbeams.blocks.service.BlockParser
import org.xbery.artbeams.blocks.service.BlockTypeRegistry
import org.xbery.artbeams.blocks.service.BlockValidator
import org.xbery.artbeams.blocks.service.GeneralBlockTypes
import org.xbery.artbeams.blocks.service.StrictMarkdown
import java.io.File

class SalesPageValidatorTest :
    StringSpec({
        val parser = BlockParser(BlockTypeRegistry(listOf(GeneralBlockTypes(), SalesBlockTypes())))
        val blockValidator = BlockValidator(StrictMarkdown())
        val validator = SalesPageValidator(blockValidator, StrictMarkdown())

        fun problems(text: String) = validator.validate(parser.parse(text))

        fun errors(text: String) = problems(text).filter { it.severity == BlockProblem.Severity.ERROR }.map { "${it.line}: ${it.message}" }

        fun warnings(text: String) = problems(text).filter { it.severity == BlockProblem.Severity.WARNING }.map { "${it.line}: ${it.message}" }

        "current sleep page has no problem" {
            problems(checkNotNull(javaClass.getResource("/salespages/sleep-ebook.md")).readText()).shouldBeEmpty()
        }

        "mistakes that prevent saving" {
            mapOf(
                "::: cta\n:::\n::: hero\n# A\n:::\n::: hero\n# A\n:::" to "6: Block \"hero\" can be in the text only 1x.",
                "::: facts\n### A\n:::" to "1: Block \"facts\" needs 3 to 4 items (### heading and a text), it has 1.",
                "::: cards\n:::" to "1: Block \"cards\" needs 1 to 12 items (### heading and a text), it has 0.",
                "::: cards\n\n### A {icon=rocket}\n:::" to "3: Unknown icon \"rocket\".",
                "::: images\n![A](/media/a.jpg)\n\nText\n:::\n::: images\n:::" to "6: Block \"images\" needs 1 to 6 images, it has 0.",
                "::: band image=\"https://a.cz/a.png\"\n:::" to "1: Parameter image=\"https://a.cz/a.png\" is not correct, use an image from",
                "::: text tone=\"red\"\n:::" to "1: Parameter tone=\"red\" is not correct, use one of: white, tint.",
                "::: testimonials limit=\"0\"\n:::" to "1: Parameter limit=\"0\" is not correct",
                "::: text\nA\n\n{{cena}}\n:::" to "4: Unknown data {{cena}}.",
                "::: cards\n### A\n<b>x</b>\n:::" to "3: HTML is not allowed here: <b>"
            ).forEach { (text, expected) -> errors(text).first() shouldContain expected }
        }

        "texts that visitors will not see are only warnings" {
            fun first(text: String) = warnings("$text\n::: offer\nA\n:::\n::: cta\n:::")
            val facts = "::: facts layout=\"hero\"\n### A\n### B\nText\n### C\n:::"

            first(facts) shouldBe listOf(
                "1: The page has no block hero, so the facts stay on their place.",
                "4: Facts in one line show only their headings, this text is left out."
            )
            first("::: hero\n# A\n:::\n$facts\n${facts.replace("Text\n", "")}") shouldBe listOf(
                "7: Facts in one line show only their headings, this text is left out.",
                "10: Only the first facts are in the block hero, these stay on their place."
            )
            first("::: hero\n# A\n:::\n::: facts layout=\"hero\"\n## Nadpis\n### A\n### B\n### C\n:::").single() shouldContain
                "4: Facts in the block hero"
            first("::: images\n## Nadpis\n![A](/media/a.jpg)\n:::").shouldBeEmpty()
            first("::: images\n![A](/media/a.jpg)\nText\n:::").single() shouldContain "shows a text only above the images"
        }

        "incomplete texts are only warnings" {
            val page = "::: offer\nA\n:::\n::: hero\nText\n:::\n::: text\n# Nadpis\n[Doplňte text]\n:::\n::: guarantee\nVrácení do 30 dnů\n:::"

            errors(page).shouldBeEmpty()
            warnings(page).map { it.take(38) } shouldBe listOf(
                "1: The page has no block \"cta\". It rep",
                "4: The block hero has no main heading ",
                "8: The main heading (# ...) should be ",
                "9: This text is not finished: [Doplňte",
                "12: Use {{returnDays}} or {{price}} in"
            )
        }

        "parameters are checked for sample texts and unknown data" {
            errors("::: offer button=\"Koupit za {{price}}\"\n:::").shouldBeEmpty()
            errors("::: offer button=\"{{wrong}}\"\n:::").single() shouldContain "1: Unknown data {{wrong}}"
            warnings("::: offer button=\"[Doplňte\"\n:::\n::: cta\n:::").single() shouldContain "1: This text is not finished"
        }

        "hero can have the photo in the background and one box with the price" {
            val page = "::: offer buttonPrice=\"true\"\n:::\n::: hero layout=\"background\"\n# Pevně *spát*\n\n### Cena\nBonus\n:::\n::: cta\n:::"

            problems(page).shouldBeEmpty()
            errors("::: hero\n### A\n### B\n:::").single() shouldContain "needs 0 to 1 items"
        }

        "number with a space that does not break is found" {
            warnings("::: offer\n:::\n::: cta\n:::\n::: price\n490\u00A0Kč\n:::").single() shouldContain "6: Use {{returnDays}}"
        }

        "sale blocks are refused in an ordinary article, general blocks and unknown placeholders are allowed" {
            val document = parser.parse("::: cards\n### A\n{{x}}\n:::\n::: price\n:::")

            blockValidator.validate(document, BlockPlacement.EVERYWHERE).map { "${it.line}: ${it.message}" } shouldBe
                listOf("5: Block \"price\" can be used only on the page of a product.")
        }

        "all icons are in the public icon sprite" {
            val sprite = File("src/main/resources/static/icons/custom-icons.svg").readText()
            BlockItem.ICONS.filter { "id=\"icon-$it\"" !in sprite }.shouldBeEmpty()
        }

        "price written by hand in the price box of the hero is found" {
            warnings("::: offer\n:::\n::: hero\n# A\n### Cena 490 Kč\nVrácení do 30 dní\n:::\n::: cta\n:::").map { it.substringBefore(":") } shouldBe
                listOf("5", "6")
        }

        "number of days written by hand in the note under the price is found" {
            val page = "::: offer\n:::\n::: cta\n:::\n::: price note=\"{{returnDays}} dní\"\n:::"

            problems(page).shouldBeEmpty()
            warnings(page.replace("{{returnDays}}", "30")).single() shouldContain "5: Use {{returnDays}}"
        }

        "text in a set of images is not shown, the author gets a warning" {
            warnings("::: offer\n:::\n::: cta\n:::\n::: images\n![A](/media/a.jpg)\nText\n:::").single() shouldContain
                "5: Block \"images\" shows a text only above the images"
        }
    })
