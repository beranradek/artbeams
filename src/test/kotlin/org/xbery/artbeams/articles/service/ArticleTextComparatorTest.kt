package org.xbery.artbeams.articles.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.xbery.artbeams.articles.domain.ArticleTextComparison
import org.xbery.artbeams.articles.domain.DiffLineType
import org.xbery.artbeams.articles.domain.DiffLineType.ADDED
import org.xbery.artbeams.articles.domain.DiffLineType.REMOVED
import org.xbery.artbeams.articles.domain.DiffLineType.SKIPPED
import org.xbery.artbeams.articles.domain.DiffLineType.UNCHANGED
import kotlin.random.Random

class ArticleTextComparatorTest :
    StringSpec({
        fun ArticleTextComparison.describe() = lines.map { line ->
            line.type to line.parts.joinToString("") { if (it.changed) "[${it.text}]" else it.text }
        }

        "marks changed words of a line" {
            ArticleTextComparator.compare("Title\n\nBuy the course for 100 CZK", "Title\n\nBuy the new course for 200 CZK").describe() shouldBe
                listOf(
                    UNCHANGED to "Title",
                    UNCHANGED to "",
                    REMOVED to "Buy the course for [100] CZK",
                    ADDED to "Buy the[ new] course for [200] CZK"
                )
        }

        "different lines are not compared by words" {
            ArticleTextComparator.compare("Příliš žluťoučký kůň", "Something else").describe() shouldBe
                listOf(REMOVED to "Příliš žluťoučký kůň", ADDED to "Something else")
        }

        "added and removed lines" {
            val comparison = ArticleTextComparator.compare("a\nb\nc", "b\nc\nd")
            comparison.describe() shouldBe listOf(REMOVED to "a", UNCHANGED to "b", UNCHANGED to "c", ADDED to "d")
            comparison.addedCount shouldBe 1
            comparison.removedCount shouldBe 1
        }

        "both texts can be read from the comparison" {
            val random = Random(1)
            repeat(300) {
                fun text() = (
                    0..random.nextInt(
                        3
                    )
                ).joinToString("\n") { (0..random.nextInt(9)).joinToString(" ") { "abcd"[random.nextInt(4)].toString() } }
                val (old, new) = text() to text()
                val lines = ArticleTextComparator.compare(old, new).lines

                fun side(other: DiffLineType) = lines.filter { it.type != other }.joinToString("\n") { l -> l.parts.joinToString("") { it.text } }
                side(ADDED) shouldBe old
                side(REMOVED) shouldBe new
            }
        }

        "distant unchanged lines are skipped" {
            val lines = (1..30).map { "line $it" }
            val comparison = ArticleTextComparator.compare(
                lines.joinToString("\n"),
                (lines.take(9) + "x" + lines.drop(10).take(10) + "y" + lines.drop(21)).joinToString("\n")
            )
            comparison.lines
                .filter { it.type == SKIPPED }
                .map { it.skippedCount }
                .shouldContainExactly(6, 4, 6)
            comparison.lines.size shouldBe 3 + 4 + 12
        }

        "different line ends are the same text" {
            ArticleTextComparator.compare("a\r\nb\r\n", "a\nb").identical shouldBe true
            ArticleTextComparator.compare("", "a").identical shouldBe false
        }

        "long lines are compared without words" {
            val comparison = ArticleTextComparator.compare("word ".repeat(20_000) + "a", "word ".repeat(20_000) + "b")
            comparison.lines.map { it.type }.shouldContainExactly(REMOVED, ADDED)
            comparison.lines.none { line -> line.parts.any { it.changed } } shouldBe true
        }
    })
