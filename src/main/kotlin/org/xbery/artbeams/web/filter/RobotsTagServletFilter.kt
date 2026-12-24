package org.xbery.artbeams.web.filter

import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.xbery.artbeams.common.seo.NoIndexPages
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse

/**
 * Adds X-Robots-Tag header to utility pages that must not be indexed, see [NoIndexPages].
 * @author Radek Beran
 */
@Component
// Reason: Must run before Spring Security, so also its responses (e.g. redirects to login) have the header.
@Order(SecurityFilterProperties.DEFAULT_FILTER_ORDER - 1)
class RobotsTagServletFilter : Filter {
    override fun doFilter(request: ServletRequest, response: ServletResponse, chain: FilterChain) {
        val req = request as HttpServletRequest
        if (NoIndexPages.contains(req.requestURI.removePrefix(req.contextPath.orEmpty()))) {
            (response as HttpServletResponse).setHeader(ROBOTS_TAG_HEADER, NoIndexPages.ROBOTS_DIRECTIVES)
        }
        chain.doFilter(request, response)
    }

    companion object {
        const val ROBOTS_TAG_HEADER = "X-Robots-Tag"
    }
}
