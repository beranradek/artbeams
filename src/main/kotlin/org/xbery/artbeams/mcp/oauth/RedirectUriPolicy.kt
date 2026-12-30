package org.xbery.artbeams.mcp.oauth

import org.springframework.stereotype.Component
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.config.McpProperties
import java.net.URI

/**
 * Addresses to which a user can be sent back with an authorization code: an application on the user's computer, or a web client
 * from the settings. Nobody can register an own website and lure the code there.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class RedirectUriPolicy(
    private val properties: McpProperties
) {
    fun isAllowed(redirectUri: String): Boolean {
        val uri = parse(redirectUri) ?: return false
        return isLoopback(uri) || (uri.scheme == "https" && uri.port == -1 && uri.host in properties.redirectHosts)
    }

    /**
     * Whether the requested address is one of the registered ones. The port of an application on the user's computer can differ,
     * because it uses any free port (RFC 8252). Unlike Spring Security, it is allowed also for the name `localhost`, which MCP clients use.
     */
    fun matches(requestedUri: String, registeredUris: Set<String>): Boolean {
        if (!isAllowed(requestedUri)) return false
        if (requestedUri in registeredUris) return true
        val requested = parse(requestedUri) ?: return false
        return isLoopback(requested) && registeredUris.mapNotNull(::parse).any { isLoopback(it) && withoutPort(it) == withoutPort(requested) }
    }

    fun isLoopback(redirectUri: String): Boolean = parse(redirectUri)?.let(::isLoopback) == true

    private fun isLoopback(uri: URI): Boolean = uri.scheme == "http" && uri.host in LOOPBACK_HOSTS

    private fun withoutPort(uri: URI) = listOf(uri.host, uri.rawPath.orEmpty(), uri.rawQuery)

    private fun parse(value: String): URI? = runCatching { URI(value) }
        .getOrNull()
        ?.takeIf { value.length <= MAX_LENGTH && it.host != null && it.rawUserInfo == null && it.rawFragment == null }

    private companion object {
        const val MAX_LENGTH = 500
        val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "[::1]")
    }
}
