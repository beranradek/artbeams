package org.xbery.artbeams.emailtemplates.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class EmailTemplateRendererTest :
    StringSpec({
        "escapes values inserted into HTML" {
            EmailTemplateRenderer.renderHtml("<p>{{name}}</p>", mapOf("name" to "<Radek & Amy>")) shouldBe "<p>&lt;Radek &amp; Amy&gt;</p>"
        }
        "keeps subject values as plain text" {
            EmailTemplateRenderer.renderSubject("Hello {{name}}", mapOf("name" to "Radek")) shouldBe "Hello Radek"
        }
        "rejects an undefined placeholder" {
            shouldThrow<IllegalArgumentException> { EmailTemplateRenderer.renderHtml("{{missing}}", emptyMap()) }
            shouldThrow<IllegalArgumentException> { EmailTemplateRenderer.renderHtml("{{#missing}}a{{/missing}}", emptyMap()) }
        }
        "leaves out a part with a blank value, also inside another part" {
            val source = "me{{#name}} ({{name}}{{#address}}, {{address}}{{/address}}){{/name}}."

            fun render(name: String, address: String) = EmailTemplateRenderer.renderHtml(source, mapOf("name" to name, "address" to address))
            render("Jan", "Street 1") shouldBe "me (Jan, Street 1)."
            render("Jan", " ") shouldBe "me (Jan)."
            render("", "Street 1") shouldBe "me."
        }
        "rejects a part without its beginning or end" {
            listOf("{{#name}}a", "a{{/name}}", "{{#name}}a{{/nmae}}").forEach { source ->
                shouldThrow<IllegalArgumentException> { EmailTemplateRenderer.renderHtml(source, mapOf("name" to "Jan")) }
            }
        }
        "does not take a value as a part or a placeholder" {
            val variables = mapOf("name" to "{{#empty}}x{{/empty}}{{empty}}", "empty" to "")
            EmailTemplateRenderer.renderSubject("{{name}}", variables) shouldBe "{{#empty}}x{{/empty}}{{empty}}"
        }
    })
