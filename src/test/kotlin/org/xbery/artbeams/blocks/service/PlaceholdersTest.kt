package org.xbery.artbeams.blocks.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class PlaceholdersTest :
    StringSpec({
        val values = mapOf("price" to "290 Kč", "title" to "<b>\"Spánek\" & {{price}}</b>")

        "known placeholders are replaced by escaped values" {
            Placeholders.replace("<p>{{price}} a {{ price }}</p>", values) shouldBe "<p>290 Kč a 290 Kč</p>"
            Placeholders.replace("{{title}}", values) shouldBe "&lt;b&gt;&quot;Spánek&quot; &amp; {{price}}&lt;/b&gt;"
        }

        "unknown placeholders and other braces stay" {
            listOf("{{unknown}}", "{price}", "{{}}", "{{price}", "\$1 {{a\$1}}").forEach { Placeholders.replace(it, values) shouldBe it }
        }
    })
