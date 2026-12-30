package org.xbery.artbeams.web.filter

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

class ContentSecurityPolicyHeaderWriterTest :
    StringSpec({
        fun policy(path: String, response: MockHttpServletResponse = MockHttpServletResponse()): String? {
            val request = MockHttpServletRequest("GET", path)
            request.setAttribute(ContentSecurityPolicyServletFilter.CSP_NONCE_ATTRIBUTE, "abc")
            ContentSecurityPolicyHeaderWriter().writeHeaders(request, response)
            return response.getHeader(ContentSecurityPolicyHeaderWriter.CSP_HEADER_NAME)
        }

        "scripts in the administration need the nonce of the request" {
            policy("/admin/articles") shouldBe ContentSecurityPolicyHeaderWriter.adminPolicy("abc")
            policy("/admin/articles").orEmpty() shouldContain "script-src 'self' 'nonce-abc'"
        }

        "public pages have their policy, the member section has none" {
            policy("/article") shouldBe ContentSecurityPolicyHeaderWriter.publicPolicy("abc")
            policy("/clenska-sekce/x") shouldBe null
        }

        "a policy set by a controller stays" {
            val response = MockHttpServletResponse().apply { setHeader(ContentSecurityPolicyHeaderWriter.CSP_HEADER_NAME, "own") }
            policy("/admin/articles/preview", response) shouldBe "own"
        }
    })
