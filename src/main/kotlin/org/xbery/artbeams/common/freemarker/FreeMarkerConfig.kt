package org.xbery.artbeams.common.freemarker

import freemarker.core.HTMLOutputFormat
import freemarker.template.Configuration
import freemarker.template.TemplateExceptionHandler

/**
 * FreeMarker configuration.
 * @author Radek Beran
 */
@org.springframework.context.annotation.Configuration
open class FreemarkerConfig(
    val configuration: Configuration
) {
    init {
        // Sets the object wrapper used to wrap objects to TemplateModel(s).
        configuration.objectWrapper = Java8ObjectWrapper(Configuration.VERSION_2_3_31)

        // All ${...} outputs are HTML-escaped by default. Use ?no_esc only for trusted HTML (article bodies, JSON-LD, localisations).
        // Templates of other formats declare it explicitly, e.g. <#ftl output_format="plainText">.
        configuration.outputFormat = HTMLOutputFormat.INSTANCE

        // Reason: The default handler prints the error with the stack trace to the page.
        // Rethrown exception is logged and the user gets the common error page.
        configuration.templateExceptionHandler = TemplateExceptionHandler.RETHROW_HANDLER

        // This ensures <#import "/spring.ftl" as spring/> for all templates (internationalization using messages from properties bundle)
        configuration.setSetting(
            "auto_import",
            "spring.ftl as spring"
        ) // e.g.: 'spring.ftl as spring,layout/application.ftl as l,/macros/meh.ftl as meh'
    }
}
