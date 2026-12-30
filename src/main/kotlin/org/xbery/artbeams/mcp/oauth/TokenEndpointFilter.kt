package org.xbery.artbeams.mcp.oauth

import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import org.springframework.web.filter.OncePerRequestFilter
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse

/**
 * Refuses a request for tokens for another MCP server (parameter `resource`, RFC 8707). Spring Security ignores this parameter.
 * @author Radek Beran
 */
internal class TokenEndpointFilter(
    tokenPath: String,
    private val resource: String
) : OncePerRequestFilter() {
    private val tokenRequest = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, tokenPath)

    override fun shouldNotFilter(request: HttpServletRequest): Boolean = !tokenRequest.matches(request)

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        val requested = request.getParameterValues(AuthorizationRequestValidator.RESOURCE)
        if (AuthorizationRequestValidator.isForThisServer(requested, resource)) {
            filterChain.doFilter(request, response)
        } else {
            response.status = HttpStatus.BAD_REQUEST.value()
            response.contentType = MediaType.APPLICATION_JSON_VALUE
            response.writer.write("""{"error":"${AuthorizationRequestValidator.INVALID_TARGET}"}""")
        }
    }
}
