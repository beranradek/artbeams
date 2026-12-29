package org.xbery.artbeams.config

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.PatternLayout
import ch.qos.logback.classic.spi.LoggingEvent
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean
import org.springframework.boot.logging.logback.ExtendedWhitespaceThrowableProxyConverter
import org.springframework.core.io.ClassPathResource
import java.time.Instant

/**
 * Verifies that the console log pattern configured in application.yml masks secrets of invoicing system callbacks.
 */
class LogSecretMaskingTest :
    StringSpec({
        fun format(message: String, error: Throwable? = null): String {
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
            // Reason: the pattern prints also the time and the thread. Their random digits were sometimes the same as a searched secret.
            val event = LoggingEvent("test", logger, Level.INFO, message, error, null).apply {
                setInstant(Instant.parse("2026-01-01T10:00:00Z"))
                threadName = "main"
            }
            return layout.doLayout(event)
        }

        "masks secret query parameters in logged URLs" {
            val line = format("GET /produkt/kniha/paid?mail=a@b.cz&state=TopSecret123&cislo_objednavky=1 failed")
            line shouldNotContain "TopSecret123"
            line shouldContain "state=***&cislo_objednavky=1"
            format("GET /x?secret=abc def") shouldNotContain "abc"
        }

        "masks e-mail addresses and tokens in messages and stack traces" {
            val line = format(
                "Link /password-setup?token=Ab1+/x== for jana.nova+1@example.com",
                IllegalStateException("Rejected petr@example.com", IllegalArgumentException("to=eva@mail.example.com"))
            )

            listOf("Ab1", "jana.nova", "petr@", "eva@").forEach { line shouldNotContain it }
            listOf("token=***", "j***@example.com", "p***@example.com", "e***@mail.example.com", "LogSecretMaskingTest").forEach {
                line shouldContain it
            }
            line.split("IllegalStateException").size shouldBe 2
        }

        "masks values of a row in database errors" {
            val line = format(
                "Failed",
                IllegalStateException(
                    "null value\n  Detail: Failing row contains (1, Jana Nova, +420777123456).",
                    RuntimeException("Key (login)=(jana) already exists")
                )
            )

            listOf("Jana", "777123456", "jana").forEach { line shouldNotContain it }
            listOf("null value", "Failing row contains (***", "Key (login)=***", "LogSecretMaskingTest").forEach { line shouldContain it }
        }

        "keeps other messages unchanged" {
            format("Order 2512010001 was marked as paid (state PAID)") shouldContain
                "Order 2512010001 was marked as paid (state PAID)"
        }
    })
