package org.xbery.artbeams.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.header.writers.CacheControlHeadersWriter
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher.pathPattern
import org.springframework.security.web.util.matcher.AndRequestMatcher
import org.springframework.security.web.util.matcher.NegatedRequestMatcher
import org.springframework.security.web.util.matcher.RequestMatcher
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import org.xbery.artbeams.admin.controller.AdminHomeController.Companion.ADMIN_SECTION_PATH
import org.xbery.artbeams.emailworkflows.service.EmailSeriesMessage
import org.xbery.artbeams.members.controller.MemberSectionController
import org.xbery.artbeams.members.controller.MemberSectionController.Companion.MEMBER_SECTION_PATH
import org.xbery.artbeams.web.FreeProductController.Companion.ORDER_SUB_PATH
import org.xbery.artbeams.web.filter.ContentSecurityPolicyServletFilter

/**
 * <p>Spring security configuration. Defines secured paths of application and authentication manager implementation.
 *
 * <p>See also https://www.marcobehler.com/guides/spring-security
 *
 * @author Radek Beran
 */
@EnableWebSecurity
@Configuration
@EnableWebMvc
class SecurityConfig(
    private val loginActivityHandler: org.xbery.artbeams.users.security.LoginActivityHandler
) {

    @Bean
    @Throws(Exception::class)
    fun adminSecurityFilterChain(http: HttpSecurity): SecurityFilterChain {
        http
            .authorizeHttpRequests { request ->
                request.requestMatchers(*ResourcePaths).permitAll()
            }.authorizeHttpRequests { request ->
                request
                    // AI agent endpoints can trigger side effects (OpenAI calls, media writes) and are admin-only.
                    .requestMatchers(pathPattern("/admin/articles/agent/**"))
                    .hasAuthority("admin")
            }.authorizeHttpRequests { request ->
                request
                    // Redactor may only manage draft articles (create/edit/delete drafts).
                    // Server-side authorization must be strict; UI is only a convenience.
                    .requestMatchers(pathPattern(HttpMethod.GET, "/admin/articles"))
                    .hasAnyAuthority("admin", "redactor")
                    .requestMatchers(pathPattern(HttpMethod.GET, "/admin/articles/"))
                    .hasAnyAuthority("admin", "redactor")
                    .requestMatchers(pathPattern(HttpMethod.GET, "/admin/articles/*/edit"))
                    .hasAnyAuthority("admin", "redactor")
                    .requestMatchers(pathPattern(HttpMethod.POST, "/admin/articles/save"))
                    .hasAnyAuthority("admin", "redactor")
                    .requestMatchers(pathPattern(HttpMethod.POST, "/admin/articles/*/delete"))
                    .hasAnyAuthority("admin", "redactor")
                    // Everything else under /admin/articles is admin-only (publish/sync/reindex/etc.).
                    .requestMatchers(pathPattern("/admin/articles/**"))
                    .hasAuthority("admin")
            }.authorizeHttpRequests { request ->
                request
                    .requestMatchers(pathPattern("/admin/**"))
                    .hasAuthority("admin")
            }.authorizeHttpRequests { request ->
                request
                    .requestMatchers(pathPattern(MemberSectionController.MEMBER_SECTION_PATH + "/**"))
                    .hasAuthority("member")
            }.authorizeHttpRequests { request ->
                request.anyRequest().permitAll()
            }.formLogin { formLoginConfigurer ->
                formLoginConfigurer
                    .loginPage("/login")
                    .successHandler(loginActivityHandler)
                    .permitAll()
            }.logout { logoutConfigurer ->
                logoutConfigurer
                    .permitAll()
            }.exceptionHandling { it.accessDeniedPage("/accessDenied") }
            .headers { headersCustomizer ->
                headersCustomizer
                    .xssProtection {}
                    .addHeaderWriter { request, response ->
                        // For Content Security Policy header configuration,
                        // see also https://developer.mozilla.org/en-US/docs/Web/HTTP/CSP
                        // and https://www.baeldung.com/spring-security-csp
                        // and https://developer.chrome.com/docs/lighthouse/best-practices/csp-xss/
                        val requestPath = request.requestURI
                        if (!requestPath.startsWith(MEMBER_SECTION_PATH) &&
                            !requestPath.startsWith(ADMIN_SECTION_PATH) &&
                            !requestPath.endsWith(ORDER_SUB_PATH) &&
                            !response.containsHeader(CSP_HEADER_NAME)
                        ) {
                            val nonce = request.getAttribute(ContentSecurityPolicyServletFilter.CSP_NONCE_ATTRIBUTE)
                            // sha256 is included for style element added additionally by Facebook's sdk.js
                            val cspValue =
                                "style-src 'self' connect.facebook.net www.facebook.com www.google.com " +
                                    "fonts.googleapis.com staticxx.facebook.com " +
                                    "'sha256-0e93a8aa26cafc1b188686d61e7537f0fcb3b794a30d9b91fe616c02254dee49' " +
                                    "'nonce-$nonce' 'strict-dynamic' https: 'unsafe-inline'; " +
                                    "script-src 'self' connect.facebook.net www.facebook.com www.google.com " +
                                    "www.recaptcha.net staticxx.facebook.com 'nonce-$nonce' " +
                                    "'strict-dynamic' https: 'unsafe-inline'; " +
                                    "font-src 'self' fonts.gstatic.com cdnjs.cloudflare.com cdn.jsdelivr.net data:; " +
                                    "object-src 'none'; " +
                                    "form-action 'self'; " +
                                    "base-uri 'self'; " +
                                    "frame-src www.facebook.com web.facebook.com www.google.com www.recaptcha.net"
                            response.setHeader(CSP_HEADER_NAME, cspValue)
                        }
                    }
            }

        // For Content Security Policy header configuration, see also ContentSecurityPolicyServletFilter.
        // See also https://developer.mozilla.org/en-US/docs/Web/HTTP/CSP
        // and https://www.baeldung.com/spring-security-csp
        // and https://developer.chrome.com/docs/lighthouse/best-practices/csp-xss/
        // and https://blog.sucuri.net/2023/04/how-to-set-up-a-content-security-policy-csp-in-3-steps.html

        // By default, Spring Security rewrites all cache headers to disable caching totally for all requests.
        // So we need to disable Spring Security for static resources; or configure Spring security to send
        // disabled caching (Cache-Control: no-cache, no-store, max-age=0, must-revalidate) only for non-static resources:

        // Send disabled caching only for non-static resources:
        // TODO RBe: It seems this does not work :-/
        val resourceMatchers: List<RequestMatcher> =
            ResourcePaths.map { path -> (pathPattern(path)) }
        val notResourcesMatcher = NegatedRequestMatcher(AndRequestMatcher(resourceMatchers))
        val notResourcesHeaderWriter =
            DelegatingRequestMatcherHeaderWriter(notResourcesMatcher, CacheControlHeadersWriter())
        http.headers { headersCustomizer ->
            headersCustomizer.addHeaderWriter(notResourcesHeaderWriter)
        }
        // This is needed for generating _csrf.token that is stored in HTTP session also for public POST forms like commentAdd:
        http
            .sessionManagement { sessionManagementCustomizer ->
                sessionManagementCustomizer.sessionCreationPolicy(SessionCreationPolicy.ALWAYS)
            }.csrf { csrfCustomizer ->
                // Allowing CSRF requests for future public API
                // CORS headers should be configured for future public API
                csrfCustomizer.ignoringRequestMatchers(
                    pathPattern("/api/**"),
                    // Reason: RFC 8058 one-click unsubscribe is a POST from the mailbox provider without a CSRF token;
                    // the random token in the URL authorizes it and only stops one e-mail series.
                    pathPattern(HttpMethod.POST, EmailSeriesMessage.UNSUBSCRIBE_PATH + "/*")
                )
            }

        return http.build()
    }

    //  @Bean def corsConfigurationSource: UrlBasedCorsConfigurationSource = {
    //    // TODO: Configure CORS using application configuration
    //    // Only trusted origins should be allowed
    //    val configuration = new CorsConfiguration
    //    configuration.setAllowedOrigins(util.Arrays.asList("*"))
    //    configuration.setAllowedMethods(util.Arrays.asList("*"))
    //    configuration.setAllowedHeaders(util.Arrays.asList("*"))
    //    configuration.setAllowCredentials(true)
    //    val source = new UrlBasedCorsConfigurationSource()
    //    source.registerCorsConfiguration("/**", configuration)
    //    source
    //  }

    companion object {
        val ResourcePaths = arrayOf("/webjars/**", "/media/**", "/static/**")
        const val CSP_HEADER_NAME = "Content-Security-Policy"
    }
}
