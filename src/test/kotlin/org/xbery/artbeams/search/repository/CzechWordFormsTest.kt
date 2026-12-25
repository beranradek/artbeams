package org.xbery.artbeams.search.repository

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe

/**
 * @author Radek Beran
 */
class CzechWordFormsTest :
    StringSpec({
        "query is normalized regardless of case and diacritics" {
            SearchNormalization.normalize("  Příliš ŽLUŤOUČKÝ kůň úpěl ďábelské ÓDY ") shouldBe "prilis zlutoucky kun upel dabelske ody"
        }

        "query is split to words, short words are left out when there are longer ones" {
            CzechWordForms.words("jak se vyspat, vyspat!").shouldContainExactly("jak", "vyspat")
            CzechWordForms.words("a o").shouldContainExactly("a", "o")
            CzechWordForms.words(".*|()").shouldBeEmpty()
            CzechWordForms.words((1..50).joinToString(" ") { "word$it" }).size shouldBe 8
        }

        "forms of a word are recognized, unrelated words are not" {
            listOf(
                Triple("migrena", listOf("migrena", "migrene", "migren", "migrenozni"), listOf("migrace")),
                Triple("spanek", listOf("spanek", "spanku", "spankove"), listOf("spani", "spanelsko")),
                Triple("spanku", listOf("spanek", "spankem"), listOf("span")),
                Triple("tyden", listOf("tydnu", "tydne"), listOf("tyto")),
                Triple("hlava", listOf("hlavy", "hlavou", "hlav"), listOf("hlavni", "hlavolam")),
                Triple("noc", listOf("noci"), listOf("nocni", "pomoc")),
                Triple("den", listOf("den"), listOf("denik", "leden")),
                Triple("b12", listOf("b12"), listOf("b120")),
                Triple("se", listOf("se"), listOf("sen"))
            ).forEach { (word, forms, others) ->
                // Reason: \m and \M are boundaries of a word in PostgreSQL.
                val regex = Regex(CzechWordForms.formsPattern(word).replace("\\m", "\\b").replace("\\M", "\\b"))
                forms.filterNot { regex.containsMatchIn("text $it text") }.shouldBeEmpty()
                others.filter { regex.containsMatchIn("text $it text") }.shouldBeEmpty()
            }
        }
    })
