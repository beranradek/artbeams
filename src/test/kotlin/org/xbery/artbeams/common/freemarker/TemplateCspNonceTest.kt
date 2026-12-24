package org.xbery.artbeams.common.freemarker

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import java.io.File

/**
 * Content Security Policy blocks scripts and inline styles without a nonce, see ContentSecurityPolicyHeaderWriter.
 */
class TemplateCspNonceTest :
    FunSpec({
        test("every script and style element in templates has a nonce") {
            val elementStart = Regex("<(script|style)\\b[^>]*>")
            val templates = File("src/main/resources/templates").walk().filter { it.extension == "ftl" }

            templates
                .flatMap { file -> elementStart.findAll(file.readText()).map { "${file.name}: ${it.value}" } }
                .filterNot { "nonce=\"\${_cspNonce" in it }
                .toList()
                .shouldBeEmpty()
        }
    })
