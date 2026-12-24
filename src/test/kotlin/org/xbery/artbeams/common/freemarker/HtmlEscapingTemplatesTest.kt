package org.xbery.artbeams.common.freemarker

import freemarker.template.Configuration
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import net.formio.FormData
import net.formio.validation.ValidationResult
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.core.io.support.PathMatchingResourcePatternResolver
import org.springframework.ui.freemarker.FreeMarkerTemplateUtils
import org.xbery.artbeams.comments.controller.CommentForm
import org.xbery.artbeams.comments.domain.EditedComment
import java.util.Date

/**
 * Tests of HTML escaping of values in FreeMarker templates.
 * @author Radek Beran
 */
class HtmlEscapingTemplatesTest :
    StringSpec({
        val configuration = AnnotationConfigApplicationContext(FreeMarkerTestConfiguration::class.java).getBean(Configuration::class.java)

        fun render(templateName: String, model: Map<String, Any?>): String =
            FreeMarkerTemplateUtils.processTemplateIntoString(configuration.getTemplate(templateName), model)

        fun renderSource(source: String, model: Map<String, Any?>): String = FreeMarkerTemplateUtils.processTemplateIntoString(
            freemarker.template.Template("test", source, configuration),
            model
        )

        "all templates can be parsed with the enabled auto-escaping" {
            val templates = PathMatchingResourcePatternResolver()
                .getResources("classpath:/templates/**/*.ftl")
                .map { it.url.toString().substringAfterLast("/templates/") }
            templates.shouldNotBeEmpty()
            templates.forEach { name -> withClue(name) { shouldNotThrowAny { configuration.getTemplate(name) } } }
        }

        "escapes public comment including the name of its author" {
            val comment = mapOf("created" to Date(), "userName" to "$PROBE author", "comment" to "$PROBE text")

            val html = renderSource(
                """<#import "/comments/commentList.ftl" as list><@list.commentList title="t" />""",
                mapOf("comments" to listOf(comment))
            )

            html shouldNotContain PROBE
            html shouldContain "<cite>$ESCAPED_PROBE author</cite>"
            html shouldContain "$ESCAPED_PROBE text"
        }

        "escapes submitted values that are returned in a form" {
            val value = "\">$PROBE"
            val form = CommentForm.definition.fill(
                FormData(EditedComment("id", value, value, value, value), ValidationResult.empty)
            )

            val html = render("comments/commentFormContent.ftl", mapOf("commentForm" to form, "xlat" to emptyMap<String, String>()))

            html shouldNotContain PROBE
            html shouldContain "value=\"&quot;&gt;$ESCAPED_PROBE\""
        }

        "escapes error message on the error page" {
            val html = render(
                "error.ftl",
                mapOf(
                    "status" to 403,
                    "errorMessage" to "Invalid code=$PROBE",
                    "_url" to "http://localhost/?x=$PROBE",
                    "xlat" to FreeMarkerTestConfiguration.defaultLocalisations()
                )
            )

            html shouldNotContain PROBE
            html shouldContain "Invalid code=$ESCAPED_PROBE"
        }

        "escapes fallback error message of missing consent" {
            val html = render(
                "error.ftl",
                mapOf(
                    "status" to 401,
                    "errorCode" to "consent-required",
                    "errorMessage" to PROBE,
                    "_url" to "http://localhost/",
                    "xlat" to FreeMarkerTestConfiguration.defaultLocalisations().filterKeys { !it.startsWith("error.consent") }
                )
            )

            html shouldNotContain PROBE
        }

        "does not escape plain text e-mails" {
            val text = render(
                "user/mail/passwordSetup.body.ftl",
                mapOf("webName" to "A & B", "tokenUrl" to "http://localhost/?a=1&b=2", "senderName" to "O'Neil")
            )

            text shouldContain "A & B"
            text shouldContain "?a=1&b=2"
            text shouldContain "O'Neil"
            text.startsWith("Krásný den") shouldBe true
        }
    }) {
    companion object {
        private const val PROBE = "<i>zz</i>"
        private const val ESCAPED_PROBE = "&lt;i&gt;zz&lt;/i&gt;"
    }
}
