package org.xbery.artbeams.mcp.server

import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RestController
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.config.McpAddress
import org.xbery.artbeams.mcp.config.McpProperties
import org.xbery.artbeams.mcp.oauth.AgentPrincipal
import org.xbery.artbeams.mcp.oauth.AgentTokenIntrospector
import org.xbery.artbeams.media.service.UploadedFilePolicy
import java.util.Base64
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
    private val address: McpAddress,
    private val protocol: McpProtocol,
    private val pendingUploads: PendingUploads,
    private val agents: AgentTokenIntrospector,
    private val toolRegistry: McpToolRegistry,
    private val toolExecutor: McpToolExecutor
) {
    // Reason: an uploaded file is several times in the memory (text, bytes, picture), so uploads wait for each other by a repeated call.
    private val largeRequests = Semaphore(1)

    @PostMapping(McpProperties.ENDPOINT, consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun handle(request: HttpServletRequest): ResponseEntity<String> {
        // Reason: protection against DNS rebinding, required by the MCP specification. Usual MCP clients send no Origin.
        val origin = request.getHeader(HttpHeaders.ORIGIN)
        if (origin != null && origin != address.issuer) return ResponseEntity.status(HttpStatus.FORBIDDEN).build()

        // Reason: a request without a known length is read as a large one.
        val isLarge = request.contentLengthLong !in 0..SMALL_REQUEST_SIZE
        if (request.contentLengthLong > MAX_REQUEST_SIZE) return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).build()
        if (isLarge && !largeRequests.tryAcquire()) return busy()
        try {
            val body = request.inputStream.readNBytes(MAX_REQUEST_SIZE + 1)
            if (body.size > MAX_REQUEST_SIZE) return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).build()
            val response = protocol.handle(body, headersOf(request), agentOf(request))
            return ResponseEntity.status(response.status).contentType(MediaType.APPLICATION_JSON).body(response.body?.let(McpJson::write))
        } finally {
            if (isLarge) largeRequests.release()
        }
    }

    /** Content of a file announced by the tool `media_upload`, see [PendingUploads]. The tool then runs as if it got the content itself. */
    @PutMapping(McpProperties.UPLOAD_ENDPOINT)
    fun upload(request: HttpServletRequest): ResponseEntity<String> {
        if (request.contentLengthLong > UploadedFilePolicy.MAX_FILE_SIZE) {
            return uploadAnswer(HttpStatus.CONTENT_TOO_LARGE, mapOf("error" to "The file is larger than 4 MB"))
        }
        if (!largeRequests.tryAcquire()) return busy()
        try {
            val upload = request.getHeader(UPLOAD_TOKEN_HEADER)?.let(pendingUploads::take)
            val agent = upload?.let { agents.findAgent(it.accessId) }
                ?: return uploadAnswer(HttpStatus.UNAUTHORIZED, mapOf("error" to "The upload token is not valid, ask for a new one by media_upload"))
            val content = request.inputStream.readNBytes(UploadedFilePolicy.MAX_FILE_SIZE + 1)
            val arguments = upload.arguments + (CONTENT_ARGUMENT to Base64.getEncoder().encodeToString(content))
            val result = toolExecutor.execute(toolRegistry.tools.single { it.name == UPLOAD_TOOL }, agent, arguments)
            return uploadAnswer(if (result.isError) HttpStatus.BAD_REQUEST else HttpStatus.OK, result.data)
        } finally {
            largeRequests.release()
        }
    }

    private fun uploadAnswer(status: HttpStatus, data: Map<String, Any?>) =
        ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(McpJson.write(data))

    private fun busy(): ResponseEntity<String> =
        ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS).build()

    private fun headersOf(request: HttpServletRequest) =
        McpHeaders(request.getHeader("MCP-Protocol-Version"), request.getHeader("Mcp-Method"), request.getHeader("Mcp-Name"))

    private fun agentOf(request: HttpServletRequest): AgentPrincipal =
        (request.userPrincipal as? Authentication)?.principal as? AgentPrincipal ?: error("Request without an agent")

    companion object {
        const val UPLOAD_TOKEN_HEADER = "X-Upload-Token"
        const val UPLOAD_TOOL = "media_upload"
        const val CONTENT_ARGUMENT = "content_base64"

        /** An uploaded file of 4 MB is 5.4 MB of text in JSON. */
        private const val MAX_REQUEST_SIZE = 6 * 1024 * 1024
        private const val SMALL_REQUEST_SIZE = 1024L * 1024
        private const val RETRY_AFTER_SECONDS = "5"
    }
}
