package org.xbery.artbeams.blocks.service

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.longs.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith
import org.xbery.artbeams.blocks.domain.BlockProblem
import org.xbery.artbeams.blocks.domain.MarkdownImage
import org.xbery.artbeams.blocks.domain.MarkdownPart
import org.xbery.artbeams.common.markdown.MarkdownConverter
import java.io.File
import java.time.Duration
import kotlin.time.measureTime

class StrictMarkdownTest :
    StringSpec({
        val markdown = StrictMarkdown()

        fun html(text: String) = markdown.toHtml(text).trim()

        fun errors(text: String) = markdown.validate(MarkdownPart(text, 1)).filter { it.severity == BlockProblem.Severity.ERROR }

        "the whole style guide has the same HTML as in an ordinary article" {
            val guide = File("docs/style_guide.md").readText()

            markdown.toHtml(guide) shouldBe MarkdownConverter().markdownToHtml(guide)
            errors(guide).shouldBeEmpty()
        }

        "table has the same HTML as in an ordinary article" {
            val table = "| A | B |\n| --- | :---: |\n| 1 | **2** |\n"

            markdown.toHtml(table) shouldBe MarkdownConverter().markdownToHtml(table)
        }

        "allowed classes" {
            StrictMarkdown.CLASSES.forEach {
                html("Text **tučně**\n{.$it}") shouldBe "<p class=\"$it\">Text <strong>tučně</strong></p>"
                errors("Text\n{.$it}").shouldBeEmpty()
            }
            html("Text {.centered}") shouldBe "<p class=\"centered\">Text</p>"
            html("**Text**\n{.centered}") shouldBe "<p class=\"centered\"><strong>Text</strong></p>"
            html("Text\n{.text-box .centered}") shouldBe "<p class=\"text-box centered\">Text</p>"
            html("## Nadpis {.centered}") shouldBe "<h2 class=\"centered\">Nadpis</h2>"
            html("- a\n\n  b\n  {.text-box}\n") shouldContain "<p class=\"text-box\">b</p>"
        }

        "other attributes are printed as text and reported" {
            listOf(
                "{.evil}",
                "{#id}",
                "{onclick=\"alert(1)\"}",
                "{style=\"color:red\"}",
                "{.text-box onclick=\"alert(1)\"}",
                "{.text-box #id}",
                "{.text-box-other}",
                "{.text-box\" onclick=\"alert(1)}",
                "{ .text-box style=x }"
            ).forEach {
                listOf("Text\n$it", "Text $it", "## Text $it").forEach { text ->
                    html(text) shouldContain it.replace("\"", "&quot;")
                    html(text) shouldNotContain "class="
                    errors(text) shouldHaveSize 1
                }
            }
        }

        "allowed class in a wrong place is printed as text and reported" {
            val table = "| a |\n| --- |\n| b |\n"
            listOf(
                "Text\n{.text-box}\ndalší",
                "- položka\n{.text-box}",
                "**{.text-box}**",
                "{.text-box}",
                "$table\n{.text-box}",
                "$table{.text-box}",
                "| a |\n| --- |\n| x {.text-box} |"
            ).forEach {
                html(it) shouldContain "{.text-box}"
                errors(it) shouldHaveSize 1
            }
        }

        "attributes in code are a normal text" {
            html("`{.evil}`") shouldBe "<p><code>{.evil}</code></p>"
            errors("`{.evil}` a\n\n```\n{#id}\n```").shouldBeEmpty()
        }

        "braces that are not attributes are a normal text" {
            html("Množina {a, b} a {{price}}") shouldBe "<p>Množina {a, b} a {{price}}</p>"
            errors("Množina {a, b} a {{price}}").shouldBeEmpty()
        }

        "HTML is printed as text and reported" {
            listOf(
                "<script>alert(1)</script>",
                "a <b onclick=\"alert(1)\">b",
                "<img src=x onerror=alert(1)>",
                "a <!-- b -->",
                "<style>a{}</style>"
            ).forEach {
                Regex("<(?!/?p>)").containsMatchIn(html(it)) shouldBe false
                errors(it).isNotEmpty() shouldBe true
            }
        }

        "links have only allowed addresses" {
            listOf("https://a.cz", "HTTP://a.cz", "mailto:a@b.cz", "/clanek", "/", "#cast").forEach {
                html("[x]($it)") shouldBe "<p><a href=\"$it\">x</a></p>"
                errors("[x]($it)").shouldBeEmpty()
            }
            listOf(
                "javascript:alert(1)",
                "JaVaScript:alert(1)",
                "java&#115;cript:alert(1)",
                "&#x6A;avascript:alert(1)",
                "javascript&colon;alert(1)",
                "vbscript:x",
                "data:text/html,x",
                "//evil.cz",
                "/\\\\evil.cz",
                "&#47;/evil.cz",
                "file:///etc/passwd",
                "stranka"
            ).forEach {
                listOf("[x]($it)", "[x](<$it>)", "[x][a]\n\n[a]: $it").forEach { text ->
                    html(text) shouldNotContain "href"
                    errors(text) shouldHaveSize 1
                }
            }
            html("<javascript:alert(1)>") shouldBe "<p>javascript:alert(1)</p>"
            html("<https://a.cz/x>") shouldBe "<p><a href=\"https://a.cz/x\">https://a.cz/x</a></p>"
            html("<a@b.cz>") shouldBe "<p><a href=\"mailto:a@b.cz\">a@b.cz</a></p>"
            html("[**x** y](javascript:a) z") shouldBe "<p><strong>x</strong> y z</p>"
        }

        "characters and entities that browsers leave out or decode do not hide an address" {
            val lineEnds = listOf("&#10;", "&NewLine;", "&#13;", "&#x2028;", "&#x85;", "&#9;", "\u2028", "\u2029", "\u0085")
            val addresses =
                lineEnds.flatMap { listOf("javascript:alert(1)$it", "java${it}script:alert(1)", "data:text/html,b$it", "https://a.cz$it") } +
                    listOf("/&#47;evil.cz", "/&amp;#47;evil.cz", "/&#9;/evil.cz", "/&amp;sol;evil.cz", "https://a.cz/&amp;quot;")
            addresses.forEach {
                listOf("[x]($it)", "[x](<$it>)", "[x][a]\n\n[a]: $it", "<$it>").forEach { text ->
                    withClue(text) { Regex("<a |<img").containsMatchIn(html(text)) shouldBe false }
                }
                withClue(it) { errors("[x][a]\n\n[a]: $it") shouldHaveSize 1 }
            }
            listOf("&#47;kontakt" to "/kontakt", "https&#58;//a.cz" to "https://a.cz").forEach { (source, address) ->
                html("[x]($source)") shouldBe "<p><a href=\"$address\">x</a></p>"
            }
            html("[x](/a?b=1&c=2)") shouldBe "<p><a href=\"/a?b=1&amp;c=2\">x</a></p>"
            errors("[x](/a?b=1&c=2)").shouldBeEmpty()
        }

        "language of a code cannot add a class" {
            html("```kotlin\na\n```") shouldBe "<pre><code class=\"language-kotlin\">a\n</code></pre>"
            listOf("x&#32;fixed-top&#32;modal-backdrop", "x&Tab;y", "x\"y", "x\u2003y").forEach {
                html("```$it\na\n```") shouldBe "<pre><code>a\n</code></pre>"
                markdown.validate(MarkdownPart("```$it\na\n```", 1)) shouldHaveSize 1
            }
        }

        "text of one line is not a list or a definition" {
            markdown.toInlineHtml("1. Krok **a**") shouldBe "1. Krok <strong>a</strong>"
            markdown.toInlineHtml("- a") shouldBe "- a"
            markdown.toInlineHtml("[a]: /b") shouldBe "[a]: /b"
            markdown.toInlineHtml("[x][a]", "[a]: /b") shouldBe "<a href=\"/b\">x</a>"
            markdown.toInlineHtml("") shouldBe ""
            markdown.validateInline(MarkdownPart("<b>", 7)).single().line shouldBe 7
        }

        "long and nested texts do not stop the page" {
            val spaces = " ".repeat(20_000)
            val texts = listOf(
                "{{$spaces",
                "{$spaces${"=".repeat(20_000)}",
                "a${spaces}b",
                "a {${".centered".repeat(5_000)}}",
                ">".repeat(5_000),
                "![".repeat(2_000),
                "<a ${"b=c ".repeat(5_000)}>"
            )
            texts.forEach { text ->
                withClue(text.take(10)) {
                    measureTime {
                        html(text) shouldNotContain "<a "
                        markdown.validate(MarkdownPart(text, 1))
                        Placeholders.replace(text, mapOf("price" to "1"))
                    }.inWholeSeconds shouldBeLessThan 5
                }
            }
        }

        "text nested too deep is printed as it is and reported" {
            // 200 is stopped by the limit of depth, 20 000 also by the parser itself.
            listOf(200, 20_000).forEach { depth ->
                val text = "${">".repeat(depth)} <b>"
                html(text) shouldBe "<p>${"&gt;".repeat(depth)} &lt;b&gt;</p>"
                errors(text).single().message shouldContain "nested too deep"
            }
            html("${">".repeat(50)} a") shouldContain "<blockquote>"
            errors("${">".repeat(50)} a").shouldBeEmpty()
        }

        "images have only allowed addresses" {
            html("![A](/media/a.jpg#left \"T\")") shouldBe "<p><img src=\"/media/a.jpg#left\" alt=\"A\" title=\"T\" /></p>"
            html("![A][i]\n\n[i]: /static/images/a.jpg") shouldBe "<p><img src=\"/static/images/a.jpg\" alt=\"A\" /></p>"
            listOf(
                "https://evil.cz/a.png",
                "//evil.cz/a.png",
                "javascript:alert(1)",
                "data:image/svg+xml,x",
                "/admin/logout",
                "/media/../logout",
                "/media/%2e%2E/logout",
                "/media/.%2e/logout",
                "/static/css/a.css",
                "/media/&amp;#46;&amp;#46;/logout",
                "/media/&amp;period;&amp;period;/logout",
                "/media/.&amp;Tab;./logout",
                "/media/&#46;&#46;/logout"
            ).forEach {
                listOf("![A]($it)", "![A][i]\n\n[i]: $it").forEach { text ->
                    html(text) shouldNotContain "<img"
                    errors(text) shouldHaveSize 1
                }
            }
        }

        "values cannot leave their attribute" {
            html("![\"a](/media/a.jpg '\"><b>')") shouldBe "<p><img src=\"/media/a.jpg\" alt=\"&quot;a\" title=\"&quot;&gt;&lt;b&gt;\" /></p>"
        }

        "images are found with their description" {
            val images = markdown.findImages("![A **b**](/media/a.jpg \"T\")\n![C][i]\n![x](//evil/a.png)", "[i]: /media/c.jpg")

            images shouldBe listOf(MarkdownImage("/media/a.jpg", "A b", "T"), MarkdownImage("/media/c.jpg", "C", null))
        }

        "link without its address is reported" {
            markdown.validate(MarkdownPart("[x][nic] a [Doplňte text]", 1)).single().message shouldContain "[x][nic]"
        }

        "main headings are found" {
            markdown.findMainHeadings(MarkdownPart("# A\n\n```\n# install\n```\n\nB\n===\n\n## C", 10)) shouldBe listOf(10, 16)
        }

        "problem has the line in the whole text" {
            markdown.validate(MarkdownPart("a\n{.x *y*}\n\nb {.x} c\n{.x}", 1)).map { it.line } shouldBe listOf(1, 4, 5)
            val part = MarkdownPart("První\n\nDruhý\nřádek\n{.evil}\n\n<b>x</b>\n\n![](/media/a.jpg)", 10)

            markdown.validate(part).map { it.line to it.severity.name }.distinct() shouldBe listOf(14 to "ERROR", 16 to "ERROR", 18 to "WARNING")
        }

        "text of an ordinary author does not end with an error" {
            listOf("", "{", "}", "{}", "[", "![", "***", "| a |", "\u0000", "{{", "[x]()", "![]()", ":::", "\\{.a}").forEach {
                markdown.toHtml(it)
                markdown.validate(MarkdownPart(it, 1))
            }
        }

        "texts for which flexmark throws do not break a page" {
            listOf("[  \n]\n-", "![  \n][a]\n\n[a]: /media/a.jpg", "# [  \n]").forEach {
                markdown.toHtml(it)
                markdown.toInlineHtml(it)
                markdown.findImages(it)
                markdown.validate(MarkdownPart(it, 1))
            }
        }

        "long texts are processed quickly" {
            listOf("1. ".repeat(30_000), "a\n".repeat(50_000), "> - ".repeat(20_000)).forEach { text ->
                val start = System.nanoTime()
                markdown.toHtml(text)
                markdown.validate(MarkdownPart(text, 1))
                Duration.ofNanos(System.nanoTime() - start).toSeconds() shouldBeLessThan 5L
            }
        }

        "title of one line that is nested too deep is only its text" {
            markdown.toInlineHtml("![".repeat(300) + "a<" + "](/media/a)".repeat(300)) shouldStartWith "!["
            markdown.toInlineHtml("![".repeat(300) + "a<" + "](/media/a)".repeat(300)) shouldNotContain "<"
        }

        "class in a title and attributes in a caption of a table are reported" {
            markdown.validateInline(MarkdownPart("A {.centered}", 7)).single().line shouldBe 7
            errors("| A |\n| --- |\n| b |\n[c {.evil}]") shouldHaveSize 1
        }

        "text beside images is found" {
            markdown.hasTextBesideImages("![A *b*](/media/a.jpg)\n![B][i]", "[i]: /media/b.jpg") shouldBe false
            markdown.hasTextBesideImages("![A](/media/a.jpg)\n\nText") shouldBe true
        }
    })
