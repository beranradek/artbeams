package org.xbery.artbeams.blocks.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.xbery.artbeams.blocks.domain.BlockProblem
import org.xbery.artbeams.salespages.service.SalesBlockTypes
import org.xbery.artbeams.salespages.service.SalesPageValidator

/**
 * @author Radek Beran
 */
class BlockSamplesTest :
    StringSpec({
        val registry = BlockTypeRegistry(listOf(GeneralBlockTypes(), SalesBlockTypes()))
        val samples = BlockSamples(registry).samples
        val markdown = StrictMarkdown()
        val validator = SalesPageValidator(BlockValidator(markdown), markdown)

        "every block has a description and a sample that can be saved, with marks of unfinished texts" {
            samples.map { it.name } shouldBe registry.types.map { it.name }
            samples.filter { it.description.isBlank() }.shouldBeEmpty()
            samples.forEach { sample ->
                val document = BlockParser(registry).parse(sample.text)
                document.blocks.map { it.type.name } shouldBe listOf(sample.name)
                validator.validate(document).filter { it.severity == BlockProblem.Severity.ERROR }.shouldBeEmpty()
            }
            // Photos have no mark, the example photo does not exist and is reported by its own check.
            samples.filter { "[Doplňte" !in it.text }.map { it.name } shouldBe listOf("images")
        }

        "only sale blocks are for the page of a product" {
            samples.filter { it.isForProduct }.map { it.name } shouldBe SalesBlockTypes().types.map { it.name }
        }
    })
