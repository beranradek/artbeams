package org.xbery.artbeams.mcp.config

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty

/**
 * Component that exists only when the MCP server is switched on.
 * @author Radek Beran
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@ConditionalOnProperty(name = ["mcp.enabled"], havingValue = "true")
annotation class ConditionalOnMcp
