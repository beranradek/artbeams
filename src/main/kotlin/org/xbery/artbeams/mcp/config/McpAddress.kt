package org.xbery.artbeams.mcp.config

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.xbery.artbeams.config.repository.AppConfig
import java.net.URI

/**
 * Public address of this application for agents. Users are sent there to log in, and tokens are valid only for it.
 *
 * It is `mcp.base-url`, or the host from `web.baseUrl` in the configuration of the website, which is also used in links of e-mails.
 * The `Host` header of a request is never used, because the sender of the request chooses it.
 * The address is read at the start of the application.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class McpAddress(
    properties: McpProperties,
    appConfig: AppConfig
) {
    private val address: String? = if (properties.baseUrl.isNotBlank()) {
        parse(properties.baseUrl)?.takeIf { it.scheme == "https" || isLocal(it) }?.toString()
    } else {
        parse(appConfig.findConfig(WEBSITE_ADDRESS_KEY).orEmpty())?.let(::toPublicAddress)
    }

    // Reason: the server is on by default, so a wrong address must not stop the website. The server then only does not answer.
    val isAvailable: Boolean = address != null

    /** Address without a slash at the end. */
    val issuer: String = address ?: "https://not-available.invalid"

    /** Identifier of the MCP server. Tokens are valid only for it. */
    val resource: String = issuer + McpProperties.ENDPOINT

    init {
        val logger = LoggerFactory.getLogger(this::class.java)
        if (isAvailable) {
            logger.info(
                "MCP server for AI agents is on: $resource"
            )
        } else {
            logger.error("MCP server for AI agents is not available. $PROBLEM")
        }
    }

    private fun parse(text: String): URI? = runCatching { URI(text.trim().trimEnd('/')) }.getOrNull()?.takeIf {
        it.scheme in setOf("http", "https") && it.host != null && it.path.isNullOrEmpty() && it.query == null && it.fragment == null &&
            it.userInfo == null
    }

    private fun isLocal(uri: URI): Boolean = uri.scheme == "http" && uri.host == LOCAL_HOST

    // Reason: the application redirects each other address to this one, see UrlRedirectServletFilter, and MCP clients do not follow
    // redirects of their requests.
    private fun toPublicAddress(uri: URI): String? = when {
        isLocal(uri) -> uri.toString()
        uri.host == LOCAL_HOST || uri.port != -1 -> null
        else -> "https://" + if (uri.host.startsWith("www.")) uri.host else "www." + uri.host
    }

    companion object {
        const val PROBLEM = "Set the configuration entry web.baseUrl to the address of the website without a path, " +
            "for example https://www.example.com, and restart the application."
        private const val WEBSITE_ADDRESS_KEY = "web.baseUrl"
        private const val LOCAL_HOST = "localhost"
    }
}
