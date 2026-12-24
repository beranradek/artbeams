package org.xbery.artbeams.web.filter

import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import java.security.SecureRandom
import java.util.Base64
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse

/**
 * <p>HTTP filter for generating random Content Security Policy "nonce" for each request into cspNonce request attribute.
 *
 * <p>For Content Security Policy header configuration,
 * see also https://developer.mozilla.org/en-US/docs/Web/HTTP/CSP
 * and https://www.baeldung.com/spring-security-csp
 * and https://developer.chrome.com/docs/lighthouse/best-practices/csp-xss/
 * and https://blog.sucuri.net/2023/04/how-to-set-up-a-content-security-policy-csp-in-3-steps.html
 *
 * @author Radek Beran
 */
@Component
// Reason: Must run before Spring Security. Responses created by the security filters (e.g. 403 pages) also need
// the nonce; without it they were sent with a constant "nonce-null".
@Order(SecurityFilterProperties.DEFAULT_FILTER_ORDER - 1) // the lower number, the sooner execution
class ContentSecurityPolicyServletFilter : Filter {

    companion object {
        private const val NONCE_SIZE = 32 // recommended is at least 128 bits/16 bytes
        private val secureRandom = SecureRandom()

        private fun generateNonce(): String {
            val nonceArray = ByteArray(NONCE_SIZE)
            secureRandom.nextBytes(nonceArray)
            return Base64.getEncoder().encodeToString(nonceArray)
        }

        const val CSP_NONCE_ATTRIBUTE = "cspNonce"
    }

    override fun doFilter(request: ServletRequest, response: ServletResponse, chain: FilterChain) {
        val req = request as HttpServletRequest
        val res = response as HttpServletResponse

        // Reason: The nonce must be new for each request. An attacker could read a reused nonce from any page
        // and use it for an injected script.
        request.setAttribute(CSP_NONCE_ATTRIBUTE, generateNonce())

        chain.doFilter(req, res)
    }
}
