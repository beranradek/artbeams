package org.xbery.artbeams.mcp.oauth

import com.github.benmanes.caffeine.cache.Caffeine
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import org.xbery.artbeams.common.security.RequestLimiter
import org.xbery.artbeams.mcp.access.domain.AgentClient
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.config.McpProperties
import org.xbery.artbeams.mcp.server.McpJson
import tools.jackson.databind.JsonNode
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * Loads the description of a client application whose id is a URL (OAuth Client ID Metadata Document).
 * Reason of the limits: the URL comes from an unknown visitor. Only hosts from the settings are asked, without redirects,
 * with a short timeout and a limit of size and number of requests, so nobody can use the server to reach other addresses.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class ClientMetadataLoader(
    private val properties: McpProperties,
    private val redirectUriPolicy: RedirectUriPolicy,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)
    private val loaded = Caffeine
        .newBuilder()
        .maximumSize(MAX_CLIENTS)
        .expireAfterWrite(KEPT_WHEN_NOT_AVAILABLE)
        .build<String, AgentClient>()
    private val downloads = RequestLimiter(MAX_DOWNLOADS_PER_HOUR, Duration.ofHours(1))
    private val downloadsForAddress = RequestLimiter(MAX_DOWNLOADS_PER_HOUR_FOR_ADDRESS, Duration.ofHours(1))

    fun isMetadataUrl(clientId: String): Boolean = clientId.length <= MAX_URL_LENGTH &&
        runCatching { URI(clientId) }.getOrNull()?.let {
            it.scheme == "https" && it.host in properties.clientMetadataHosts && it.port == -1 && it.rawUserInfo == null &&
                it.rawFragment == null && it.rawPath.orEmpty().length > 1
        } == true

    /** Returns null when the description is not available or valid. */
    fun load(clientId: String): AgentClient? {
        if (!isMetadataUrl(clientId)) return null
        val known = loaded.getIfPresent(clientId)
        if (known != null && known.created.plus(FRESH).isAfter(clock.instant())) return known
        val client = if (mayDownload()) download(clientId) else null
        client?.let { loaded.put(clientId, it) }
        // Reason: a short outage of the client's website must not log out agents.
        return client ?: known
    }

    // Reason: one visitor must not use up the limit of all, then nobody could connect a new agent.
    private fun mayDownload(): Boolean {
        val request = (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request
        return downloadsForAddress.tryAcquire(request?.remoteAddr.orEmpty()) && downloads.tryAcquire(ALL_CLIENTS)
    }

    // Reason: a client is needed once in many hours, and a kept one would keep its threads.
    private fun download(clientId: String): AgentClient? = try {
        HttpClient
            .newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(TIMEOUT)
            .build()
            .use { download(clientId, it) }
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        null
    } catch (e: Exception) {
        logger.warn("Description of the MCP client on host ${URI(clientId).host} was not loaded: ${e::class.simpleName} ${e.message}")
        null
    }

    private fun download(clientId: String, httpClient: HttpClient): AgentClient {
        val request = HttpRequest
            .newBuilder(URI(clientId))
            .timeout(TIMEOUT)
            .header("Accept", "application/json")
            .build()
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream())
        return response.body().use { body ->
            require(response.statusCode() == 200) { "HTTP ${response.statusCode()}" }
            val content = body.readNBytes(MAX_SIZE + 1)
            require(content.size <= MAX_SIZE) { "the document is too long" }
            parse(clientId, McpJson.read(content), clock.instant())
        }
    }

    internal fun parse(clientId: String, document: JsonNode, now: Instant): AgentClient {
        require(document.path("client_id").asString("") == clientId) { "client_id is not the address of the document" }
        val redirectUris = document
            .path("redirect_uris")
            .values()
            .map { it.asString("") }
            .filter(redirectUriPolicy::isAllowed)
            .toSet()
        require(redirectUris.isNotEmpty()) { "no allowed redirect_uris" }
        return AgentClient(clientId, ClientNames.clean(document.path("client_name").asString("")), redirectUris, now)
    }

    private companion object {
        val TIMEOUT: Duration = Duration.ofSeconds(5)
        val FRESH: Duration = Duration.ofHours(24)
        val KEPT_WHEN_NOT_AVAILABLE: Duration = Duration.ofDays(7)
        const val MAX_SIZE = 64 * 1024
        const val MAX_CLIENTS = 50L
        const val MAX_DOWNLOADS_PER_HOUR = 300
        const val MAX_DOWNLOADS_PER_HOUR_FOR_ADDRESS = 10
        const val MAX_URL_LENGTH = 255
        const val ALL_CLIENTS = "all"
    }
}

/** Names of client applications. Everybody can choose any name, so it is only shown and never trusted. */
internal object ClientNames {
    private const val MAX_LENGTH = 100
    private val NOT_PRINTABLE = Regex("[\\p{C}\\p{Z}\"=]+")

    fun clean(name: String): String = name
        .replace(NOT_PRINTABLE, " ")
        .trim()
        .take(MAX_LENGTH)
        .ifEmpty { "Unknown application" }
}
