package org.xbery.artbeams.mcp.server

import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.config.McpProperties
import org.xbery.artbeams.mcp.oauth.AgentPrincipal
import java.util.concurrent.Semaphore
import jakarta.servlet.http.HttpServletRequest

/**
 * Endpoint of the MCP server (Streamable HTTP), see [McpProtocol].
 * Only a request with a valid access token gets here, see [org.xbery.artbeams.mcp.config.McpSecurityConfig].
 * @author Radek Beran
 */
@RestController
@ConditionalOnMcp
class McpController(
    private val properties: McpProperties,
    private val protocol: McpProtocol
) {
    // Reason: an uploaded file is several times in the memory (text, bytes, picture), so uploads wait for each other by a repeated call.
    private val largeRequests = Semaphore(1)

    @PostMapping(McpProperties.ENDPOINT, consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun handle(request: HttpServletRequest): ResponseEntity<String> {
        // Reason: protection against DNS rebinding, required by the MCP specification. Usual MCP clients send no Origin.
        val origin = request.getHeader(HttpHeaders.ORIGIN)
        if (origin != null && origin != properties.issuer) return ResponseEntity.status(HttpStatus.FORBIDDEN).build()

        // Reason: a request without a known length is read as a large one.
        val isLarge = request.contentLengthLong !in 0..SMALL_REQUEST_SIZE
        if (request.contentLengthLong > MAX_REQUEST_SIZE) return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).build()
        if (isLarge && !largeRequests.tryAcquire()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS).build()
        }
        try {
            val body = request.inputStream.readNBytes(MAX_REQUEST_SIZE + 1)
            if (body.size > MAX_REQUEST_SIZE) return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).build()
            val response = protocol.handle(body, headersOf(request), agentOf(request))
            return ResponseEntity.status(response.status).contentType(MediaType.APPLICATION_JSON).body(response.body?.let(McpJson::write))
        } finally {
            if (isLarge) largeRequests.release()
        }
    }

    private fun headersOf(request: HttpServletRequest) =
        McpHeaders(request.getHeader("MCP-Protocol-Version"), request.getHeader("Mcp-Method"), request.getHeader("Mcp-Name"))

    private fun agentOf(request: HttpServletRequest): AgentPrincipal =
        (request.userPrincipal as? Authentication)?.principal as? AgentPrincipal ?: error("Request without an agent")

    private companion object {
        /** An uploaded file of 4 MB is 5.4 MB of text in JSON. */
        const val MAX_REQUEST_SIZE = 6 * 1024 * 1024
        const val SMALL_REQUEST_SIZE = 1024L * 1024
        const val RETRY_AFTER_SECONDS = "5"
    }
}
