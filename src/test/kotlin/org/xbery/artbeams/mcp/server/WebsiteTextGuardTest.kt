package org.xbery.artbeams.mcp.server

import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec

class WebsiteTextGuardTest :
    StringSpec({
        val guard = WebsiteTextGuard(ActiveContentGuard())
        val html = "Read <a href=\"/terms\" class=\"link\">terms</a><br>now"

        fun shouldRefuse(current: String, vararg texts: String) = texts.forEach {
            withClue("$current -> $it") { shouldThrow<ToolInputException> { guard.requireSafe("website.text", current, it) } }
        }

        "ordinary texts are allowed" {
            shouldNotThrowAny {
                guard.requireSafe("website.name", "Web", "Zdraví & pohyb – {0} Kč, „hned“ (50 %)")
                guard.requireSafe("menu.item1.url", "/kontakt", "https://example.com/kontakt?a=1&b=2#c")
                guard.requireSafe("new.key", "", "Text")
                guard.requireSafe("footer", html, "<strong>Now</strong> read <a href=\"/terms\" class=\"link\">the terms</a>")
                guard.requireSafe("quote", "Say \"hello\"", "Say \"good day\"")
            }
        }

        "a text cannot leave the title, attribute or script where it is written" {
            shouldRefuse(
                "Web",
                "x\" src=\"https://evil.example.com/x.js",
                "'+alert(1)+'",
                "\\",
                "`",
                "<b>x</b>",
                "<!-- </title><img src=x onerror=alert(1)> -->",
                "</title>",
                "&lt;img&gt;",
                "&#x27;",
                "javascript:alert(1)"
            )
        }

        "a text with HTML can get only simple tags" {
            shouldRefuse(
                html,
                "<a href=\"https://evil.example.com\">x</a>",
                "<!-- </title><img src=x onerror=alert(1)> -->",
                "<img src=\"/a.png\">",
                "<b onclick=\"alert(1)\">x</b>",
                "<b class=\"x\">x</b>",
                "1 < 2"
            )
        }

        "scripts and technical settings are not for agents" {
            shouldRefuse("<script>a()</script>", "<script>b()</script>")
            shouldThrow<ToolInputException> { guard.requireSafe("recaptcha.siteKey", "a", "b") }
        }
    })
