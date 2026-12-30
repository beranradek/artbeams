package org.xbery.artbeams.mcp.access.controller

import org.slf4j.LoggerFactory
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController
import org.xbery.artbeams.mcp.access.service.ClientRegistrationException
import org.xbery.artbeams.mcp.access.service.ClientRegistrationService
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.server.McpJson
import tools.jackson.core.JacksonException
import jakarta.servlet.http.HttpServletRequest

/**
 * Registration of client applications without a login (RFC 7591), for MCP clients that do not have a Client ID Metadata Document.
 * A registered client has no rights, each access must be allowed by a logged user.
 *
 * Reason of the own endpoint: the one of Spring Security needs access tokens in the JWT format, which this server does not use.
 * @author Radek Beran
 */
@RestController
@ConditionalOnMcp
class ClientRegistrationController(
    private val registrationService: ClientRegistrationService
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @PostMapping(PATH, consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun register(request: HttpServletRequest): ResponseEntity<String> = try {
        val body = request.inputStream.readNBytes(MAX_SIZE + 1)
        if (body.size > MAX_SIZE) throw ClientRegistrationException("The request is too long")
        val client = registrationService.register(McpJson.read(body), request.remoteAddr)
        respond(
            HttpStatus.CREATED,
            mapOf(
                "client_id" to client.id,
                "client_id_issued_at" to client.created.epochSecond,
                "client_name" to client.name,
                "redirect_uris" to client.redirectUris.toList(),
                "grant_types" to listOf("authorization_code", "refresh_token"),
                "response_types" to listOf("code"),
                "token_endpoint_auth_method" to "none"
            )
        )
    } catch (e: ClientRegistrationException) {
        logger.info("Registration of an MCP client was refused: ${e.message}")
        respond(e.status, mapOf("error" to e.code, "error_description" to e.message))
    } catch (_: JacksonException) {
        respond(HttpStatus.BAD_REQUEST, mapOf("error" to "invalid_client_metadata", "error_description" to "The request is not valid JSON"))
    }

    private fun respond(status: HttpStatus, body: Map<String, Any?>) =
        ResponseEntity
            .status(status)
            .cacheControl(CacheControl.noStore())
            .contentType(MediaType.APPLICATION_JSON)
            .body(McpJson.write(body))

    companion object {
        const val PATH = "/oauth2/register"
        private const val MAX_SIZE = 16 * 1024
    }
}
