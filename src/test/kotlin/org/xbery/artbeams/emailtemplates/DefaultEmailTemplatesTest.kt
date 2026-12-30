package org.xbery.artbeams.emailtemplates

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.xbery.artbeams.emailtemplates.service.EmailTemplateRenderer
import java.io.File

/** Default texts of e-mails that a new installation gets. */
class DefaultEmailTemplatesTest :
    StringSpec({
        val row =
            Regex("""^\('email-[a-z-]+', now\(\), 'SYSTEM', now\(\), 'SYSTEM', '([a-z-]+)', '[^']*', '([^']*)', true\)""", RegexOption.MULTILINE)
        val templates = row
            .findAll(File("src/main/resources/sql/insert_config.sql").readText())
            .associate { it.groupValues[1] to it.groupValues[2] }

        fun confirmation(senderName: String, senderAddress: String) = EmailTemplateRenderer.renderHtml(
            templates.getValue("release-notification-confirmation"),
            mapOf(
                "webUrl" to "https://example.com",
                "privacyUrl" to "https://example.com/privacy",
                "confirmationUrl" to "https://example.com/confirm?token=a&b=c",
                "productTitle" to "Kniha",
                "senderName" to senderName,
                "senderAddress" to senderAddress
            )
        )

        "spacing does not depend on the default margins of a mail client" {
            templates.keys shouldHaveSize 5
            templates.forEach { (key, html) ->
                withClue(key) {
                    Regex("<p\\b[^>]*>").findAll(html).map { it.value }.toSet() shouldBe
                        setOf("<p style=\"margin:0 0 16px 0\">", "<p style=\"margin:0\">")
                    html shouldNotContain "<style"
                    html shouldNotContain "<img"
                }
            }
        }

        "a database made by migrations has the same texts" {
            val migrations = File("src/main/resources/db/migration").walk().filter { it.extension == "sql" }.joinToString("\n") { it.readText() }
            templates.forEach { (key, html) -> withClue(key) { migrations shouldContain "'$html'" } }
        }

        "signature has the name of the sender once and the address under it" {
            confirmation("Jan Novak", "Ulice 1, Mesto") shouldContain "S pozdravem<br>Jan Novak<br>Ulice 1, Mesto</p>\n<p style=\"margin:0\">Pokud"
            confirmation("Jan Novak", "") shouldContain "S pozdravem<br>Jan Novak</p>\n<p style=\"margin:0\">Pokud"
            confirmation("", "Ulice 1, Mesto") shouldContain "S pozdravem</p>"
        }

        "confirmation link is a real link with its text" {
            val link = Regex("""<a [^>]*href="https://example\.com/confirm\?token=a&amp;b=c"[^>]*>([^<]*)</a>""")
            link.find(confirmation("Jan Novak", ""))?.groupValues?.get(1) shouldBe
                "Chci potvrdit souhlas a dostat zprávu o vydání e-booku &gt;&gt;"
        }
    })
