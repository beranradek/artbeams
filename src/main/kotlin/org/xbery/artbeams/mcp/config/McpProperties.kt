package org.xbery.artbeams.mcp.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.URI
import java.time.Duration

/**
 * Settings of the MCP server for AI agents, see docs/MCP.md.
 * @author Radek Beran
 */
@ConfigurationProperties(prefix = "mcp")
data class McpProperties(
    /** The server, the login of agents and all their URLs exist only when this is true. */
    val enabled: Boolean = false,
    /** Public address of this application, for example `https://www.example.com`. Agents and users are sent there to log in. */
    val baseUrl: String = "",
    val accessTokenValidity: Duration = Duration.ofMinutes(15),
    val refreshTokenValidity: Duration = Duration.ofDays(14),
    /** The user must allow the access again after this time, also when the agent uses it all the time. */
    val maxAccessValidity: Duration = Duration.ofDays(90),
    /** Hosts from which descriptions of client applications are loaded (Client ID Metadata Documents). Empty: not supported. */
    val clientMetadataHosts: Set<String> = emptySet(),
    /** Hosts of web clients to which a user can be sent back with an authorization code. Applications on the user's computer always can. */
    val redirectHosts: Set<String> = emptySet(),
    val limits: Limits = Limits()
) {
    /** Limits for one user. */
    data class Limits(
        val callsPerMinute: Int = 120,
        val changesPerMinute: Int = 20,
        val changesPerHour: Int = 200,
        val uploadsPerHour: Int = 30,
        val uploadsPerDay: Int = 100,
        val uploadMegabytesPerHour: Int = 50,
        val uploadMegabytesPerDay: Int = 200
    )

    /** Address without a slash at the end. */
    val issuer: String = baseUrl.trim().trimEnd('/')

    /** Identifier of the MCP server. Tokens are valid only for it. */
    val resource: String = issuer + ENDPOINT

    init {
        if (enabled) requireSafeBaseUrl()
    }

    // Reason: a wrong address must stop the start. Otherwise tokens could travel without encryption, or no client could connect.
    private fun requireSafeBaseUrl() {
        val uri = runCatching { URI(issuer) }.getOrNull()
        require(uri != null && uri.host != null && uri.path.isNullOrEmpty() && uri.query == null && uri.fragment == null) {
            "mcp.base-url must be the address of the application without a path, for example https://www.example.com"
        }
        require(uri.scheme == "https" || (uri.scheme == "http" && uri.host == "localhost")) {
            "mcp.base-url must use https, only http://localhost is allowed without it"
        }
    }

    companion object {
        const val ENDPOINT = "/mcp"
        const val UPLOAD_ENDPOINT = "$ENDPOINT/uploads"
    }
}
