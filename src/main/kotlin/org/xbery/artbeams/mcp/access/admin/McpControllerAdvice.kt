package org.xbery.artbeams.mcp.access.admin

import org.springframework.web.bind.annotation.ControllerAdvice
import org.springframework.web.bind.annotation.ModelAttribute
import org.xbery.artbeams.mcp.config.ConditionalOnMcp

/**
 * Shows the link to connected agents in the administration when the MCP server is switched on.
 * @author Radek Beran
 */
@ControllerAdvice(basePackages = ["org.xbery.artbeams"])
@ConditionalOnMcp
class McpControllerAdvice {
    @ModelAttribute("_isMcpEnabled")
    fun isMcpEnabled(): Boolean = true
}
