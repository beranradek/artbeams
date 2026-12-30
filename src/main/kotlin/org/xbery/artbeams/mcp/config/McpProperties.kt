package org.xbery.artbeams.mcp.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * Settings of the MCP server for AI agents, see docs/MCP.md.
 * @author Radek Beran
 */
@ConfigurationProperties(prefix = "mcp")
data class McpProperties(
    /** The server, the login of agents and all their URLs exist only when this is true. */
    val enabled: Boolean = false,
    /** Address of this application when it is not the one from the configuration of the website, see [McpAddress]. */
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

    companion object {
        const val ENDPOINT = "/mcp"
        const val UPLOAD_ENDPOINT = "$ENDPOINT/uploads"
    }
}
