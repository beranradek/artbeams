package org.xbery.artbeams.mcp.server

import org.springframework.stereotype.Component
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.tools.ArticleTools
import org.xbery.artbeams.mcp.tools.CourseTools
import org.xbery.artbeams.mcp.tools.EmailTemplateTools
import org.xbery.artbeams.mcp.tools.EmailWorkflowTools
import org.xbery.artbeams.mcp.tools.LocalisationTools
import org.xbery.artbeams.mcp.tools.MediaTools
import org.xbery.artbeams.mcp.tools.ProductFaqTools
import org.xbery.artbeams.mcp.tools.ProductTestimonialTools
import org.xbery.artbeams.mcp.tools.ProductTools

/**
 * All tools of the MCP server.
 * Reason of the explicit parameters: tools are never collected automatically. Nothing new can be reached by agents until somebody
 * adds it here and to the list in `McpToolRegistryTest`.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class McpToolRegistry(
    articles: ArticleTools,
    media: MediaTools,
    localisations: LocalisationTools,
    products: ProductTools,
    productFaqs: ProductFaqTools,
    productTestimonials: ProductTestimonialTools,
    courses: CourseTools,
    emailTemplates: EmailTemplateTools,
    emailWorkflows: EmailWorkflowTools
) {
    val tools: List<McpTool> =
        listOf(articles, media, localisations, products, productFaqs, productTestimonials, courses, emailTemplates, emailWorkflows)
            .flatMap(McpToolGroup::tools)
}
