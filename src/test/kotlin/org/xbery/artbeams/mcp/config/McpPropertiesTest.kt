package org.xbery.artbeams.mcp.config

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.annotation.ClassPathBeanDefinitionScanner
import org.springframework.mock.env.MockPropertySource
import java.io.File

class McpPropertiesTest :
    StringSpec({
        "the address must be safe when the server is on" {
            McpProperties(enabled = true, baseUrl = "https://www.example.com/").resource shouldBe "https://www.example.com/mcp"
            McpProperties(enabled = true, baseUrl = "http://localhost:8080").issuer shouldBe "http://localhost:8080"
            McpProperties().enabled shouldBe false
            listOf("", "http://www.example.com", "https://www.example.com/blog", "www.example.com", "https://www.example.com?x=1").forEach {
                withClue(it) { shouldThrow<IllegalArgumentException> { McpProperties(enabled = true, baseUrl = it) } }
            }
        }

        "without the setting only the service that ends access and its repository exist" {
            listOf(null, "false").forEach { value ->
                val context = AnnotationConfigApplicationContext()
                value?.let { context.environment.propertySources.addFirst(MockPropertySource("test").withProperty("mcp.enabled", it)) }
                ClassPathBeanDefinitionScanner(context, true, context.environment).scan("org.xbery.artbeams.mcp")
                val expected = setOf("agentAccessService", "agentAuthorizationRepository")
                context.beanDefinitionNames
                    .filter {
                        !it.startsWith(
                            "org.springframework"
                        ) && it !in expected && !it.startsWith("mcpTestServer")
                    }.shouldBeEmpty()
            }
        }

        "the server is off in the delivered settings" {
            File("src/main/resources/application.yml").readLines().filter { it.startsWith("mcp.enabled") } shouldBe
                listOf("mcp.enabled: \${MCP_ENABLED:false}")
        }
    })
