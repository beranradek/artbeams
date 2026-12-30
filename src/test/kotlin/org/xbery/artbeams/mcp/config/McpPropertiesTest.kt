package org.xbery.artbeams.mcp.config

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.annotation.ClassPathBeanDefinitionScanner
import org.springframework.mock.env.MockPropertySource
import java.io.File

class McpPropertiesTest :
    StringSpec({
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

        "the server is on in production with a switch, and off elsewhere" {
            fun setting(file: String) = File("src/main/resources/$file").readLines().filter { it.startsWith("mcp.enabled") }
            setting("application-prod.yml") shouldBe listOf("mcp.enabled: \${MCP_ENABLED:true}")
            setting("application.yml") shouldBe listOf("mcp.enabled: \${MCP_ENABLED:false}")
        }
    })
