package org.xbery.artbeams.config

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.PatternLayout
import ch.qos.logback.classic.spi.LoggingEvent
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean
import org.springframework.boot.logging.logback.ExtendedWhitespaceThrowableProxyConverter
import org.springframework.core.io.ClassPathResource

/**
 * Verifies that the console log pattern configured in application.yml masks secrets of invoicing system callbacks.
 */
class LogSecretMaskingTest :
    StringSpec({
        fun format(message: String): String {
            val yaml = YamlPropertiesFactoryBean()
            yaml.setResources(ClassPathResource("application.yml"))
            val pattern = requireNotNull(yaml.getObject()).getProperty("logging.pattern.console")
            val context = LoggerContext()

            @Suppress("UNCHECKED_CAST")
            val registry = context.getObject(ch.qos.logback.core.CoreConstants.PATTERN_RULE_REGISTRY)
                as? MutableMap<String, String> ?: mutableMapOf<String, String>().also {
                context.putObject(ch.qos.logback.core.CoreConstants.PATTERN_RULE_REGISTRY, it)
            }
            registry["wEx"] = ExtendedWhitespaceThrowableProxyConverter::class.java.name
            val layout = PatternLayout()
            layout.context = context
            layout.pattern = pattern
            layout.start()
            val logger = context.getLogger("test")
            return layout.doLayout(LoggingEvent("test", logger, Level.INFO, message, null, null))
        }

        "masks secret query parameters in logged URLs" {
            val line = format("GET /produkt/kniha/paid?mail=a@b.cz&state=TopSecret123&cislo_objednavky=1 failed")
            line shouldNotContain "TopSecret123"
            line shouldContain "state=***&cislo_objednavky=1"
            format("GET /x?secret=abc def") shouldNotContain "abc"
        }

        "keeps other messages unchanged" {
            format("Order 2512010001 was marked as paid (state PAID)") shouldContain
                "Order 2512010001 was marked as paid (state PAID)"
        }
    })
