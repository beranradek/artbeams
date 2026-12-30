package org.xbery.artbeams.mcp.config

import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.core.AuthorizationGrantType
import org.springframework.security.oauth2.core.ClientAuthenticationMethod
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationServerMetadata
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationServerMetadataClaimNames
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationProvider
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings
import org.springframework.security.oauth2.server.authorization.token.DelegatingOAuth2TokenGenerator
import org.springframework.security.oauth2.server.authorization.token.OAuth2AccessTokenGenerator
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.HttpStatusEntryPoint
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint
import org.springframework.security.web.authentication.preauth.AbstractPreAuthenticatedProcessingFilter
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher.pathPattern
import org.springframework.security.web.util.matcher.OrRequestMatcher
import org.xbery.artbeams.mcp.access.controller.AgentConsentController
import org.xbery.artbeams.mcp.access.controller.ClientRegistrationController
import org.xbery.artbeams.mcp.access.domain.McpScope
import org.xbery.artbeams.mcp.oauth.AgentAuthorizationStore
import org.xbery.artbeams.mcp.oauth.AgentRegisteredClientRepository
import org.xbery.artbeams.mcp.oauth.AgentTokenIntrospector
import org.xbery.artbeams.mcp.oauth.AuthorizationRequestValidator
import org.xbery.artbeams.mcp.oauth.AuthorizationResponseHandler
import org.xbery.artbeams.mcp.oauth.PublicClientTokenConverter
import org.xbery.artbeams.mcp.oauth.PublicClientTokenProvider
import org.xbery.artbeams.mcp.oauth.RedirectUriPolicy
import org.xbery.artbeams.mcp.oauth.RefreshTokenGenerator
import org.xbery.artbeams.mcp.oauth.TokenEndpointFilter
import java.time.Clock

/**
 * Security of the MCP server. It adds two filter chains for its own URLs before the chain of the website in
 * [org.xbery.artbeams.config.SecurityConfig]. The login page, sessions and roles of the website do not change. Users log in there,
 * and an access token of an agent is accepted only by the chain of the MCP endpoint, never by the administration.
 * @author Radek Beran
 */
@Configuration
@ConditionalOnMcp
@EnableConfigurationProperties(McpProperties::class)
class McpSecurityConfig(
    private val properties: McpProperties,
    private val address: McpAddress,
    private val clock: Clock
) {
    /** Endpoint for agents: only a valid access token, no session and no cookies. */
    @Bean
    @Order(2)
    fun mcpSecurityFilterChain(http: HttpSecurity, tokenIntrospector: AgentTokenIntrospector): SecurityFilterChain {
        if (!address.isAvailable) return notFound(http, "${McpProperties.ENDPOINT}/**", "$RESOURCE_METADATA_PATH/**")
        val unauthorized = BearerTokenAuthenticationEntryPoint().apply {
            setResourceMetadataParameterResolver { address.issuer + RESOURCE_METADATA_PATH + McpProperties.ENDPOINT }
        }
        return http
            .securityMatcher(
                OrRequestMatcher(
                    pathPattern(McpProperties.ENDPOINT),
                    pathPattern(McpProperties.UPLOAD_ENDPOINT),
                    pathPattern("$RESOURCE_METADATA_PATH/**")
                )
            ).authorizeHttpRequests {
                it
                    // Reason: it needs a token for one upload that the controller checks, see PendingUploads.
                    .requestMatchers(pathPattern(HttpMethod.PUT, McpProperties.UPLOAD_ENDPOINT))
                    .permitAll()
                    .anyRequest()
                    .authenticated()
            }.sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            // Reason: the browser sends no credentials here by itself, so there is nothing that another website could misuse.
            .csrf { it.disable() }
            .requestCache { it.disable() }
            .logout { it.disable() }
            .exceptionHandling { it.authenticationEntryPoint(unauthorized) }
            .oauth2ResourceServer { server ->
                server
                    .authenticationEntryPoint(unauthorized)
                    .opaqueToken { it.introspector(tokenIntrospector) }
                    .protectedResourceMetadata { metadata ->
                        metadata.protectedResourceMetadataCustomizer { builder ->
                            builder
                                .resource(address.resource)
                                .authorizationServer(address.issuer)
                                .scopes { it.addAll(McpScope.VALUES) }
                                .tlsClientCertificateBoundAccessTokens(false)
                                .resourceName("Artbeams CMS")
                        }
                    }
            }.build()
    }

    /** Login of agents by OAuth 2.1: the user logs in on the login page of the website and allows the access. */
    @Bean
    @Order(3)
    fun agentAuthorizationSecurityFilterChain(
        http: HttpSecurity,
        clients: AgentRegisteredClientRepository,
        authorizations: AgentAuthorizationStore,
        redirectUriPolicy: RedirectUriPolicy,
        responseHandler: AuthorizationResponseHandler
    ): SecurityFilterChain {
        if (!address.isAvailable) return notFound(http, "/oauth2/**", "/.well-known/oauth-authorization-server/**")
        val settings = AuthorizationServerSettings.builder().issuer(address.issuer).build()
        val authorizationServer = OAuth2AuthorizationServerConfigurer()
        val requestValidator = AuthorizationRequestValidator(redirectUriPolicy, address.resource)
        return http
            .securityMatcher(OrRequestMatcher(authorizationServer.endpointsMatcher, pathPattern("/oauth2/**")))
            .with(authorizationServer) { server ->
                server
                    .registeredClientRepository(clients)
                    .authorizationService(authorizations)
                    .authorizationConsentService(NoRememberedConsent)
                    .authorizationServerSettings(settings)
                    .tokenGenerator(
                        DelegatingOAuth2TokenGenerator(OAuth2AccessTokenGenerator().apply { setClock(clock) }, RefreshTokenGenerator(clock))
                    ).authorizationServerMetadataEndpoint { it.authorizationServerMetadataCustomizer(::describeServer) }
                    .clientAuthentication { client ->
                        client
                            .authenticationConverter(PublicClientTokenConverter(settings.tokenRevocationEndpoint))
                            .authenticationProvider(PublicClientTokenProvider(clients))
                    }.authorizationEndpoint { endpoint ->
                        endpoint
                            .consentPage(AgentConsentController.PATH)
                            .authorizationResponseHandler(responseHandler)
                            .errorResponseHandler(responseHandler)
                            .authenticationProviders { providers ->
                                providers.filterIsInstance<OAuth2AuthorizationCodeRequestAuthenticationProvider>().single().apply {
                                    setAuthenticationValidator(requestValidator)
                                    // Reason: a name of a client can be chosen by anybody, so the user confirms each new access.
                                    setAuthorizationConsentRequired { true }
                                }
                            }
                    }
            }.authorizeHttpRequests { request ->
                request
                    .requestMatchers(pathPattern(HttpMethod.POST, ClientRegistrationController.PATH))
                    .permitAll()
                    .requestMatchers(pathPattern(settings.authorizationEndpoint), pathPattern(HttpMethod.GET, AgentConsentController.PATH))
                    .hasAnyAuthority(*AgentTokenIntrospector.EDITOR_ROLES.toTypedArray())
                    // Reason: here it means a known client with a valid code or token, a user with a session cannot be one.
                    .requestMatchers(pathPattern(settings.tokenEndpoint), pathPattern(settings.tokenRevocationEndpoint))
                    .authenticated()
                    .anyRequest()
                    .denyAll()
            }.csrf { it.ignoringRequestMatchers(pathPattern(HttpMethod.POST, ClientRegistrationController.PATH)) }
            .exceptionHandling { handling ->
                handling.defaultAuthenticationEntryPointFor(
                    LoginUrlAuthenticationEntryPoint("/login"),
                    OrRequestMatcher(pathPattern(settings.authorizationEndpoint), pathPattern(AgentConsentController.PATH))
                )
                handling.accessDeniedPage("/accessDenied")
            }.addFilterBefore(
                TokenEndpointFilter(settings.tokenEndpoint, address.resource),
                AbstractPreAuthenticatedProcessingFilter::class.java
            ).build()
    }

    /** All requests are answered as if the server did not exist. */
    private fun notFound(http: HttpSecurity, vararg paths: String): SecurityFilterChain = http
        .securityMatcher(OrRequestMatcher(paths.map { pathPattern(it) }))
        .authorizeHttpRequests { it.anyRequest().denyAll() }
        .csrf { it.disable() }
        .requestCache { it.disable() }
        .exceptionHandling { handling ->
            handling
                .authenticationEntryPoint(HttpStatusEntryPoint(HttpStatus.NOT_FOUND))
                .accessDeniedHandler { _, response, _ -> response.sendError(HttpStatus.NOT_FOUND.value()) }
        }.build()

    private fun describeServer(metadata: OAuth2AuthorizationServerMetadata.Builder) {
        val onlyPublicClients: (MutableList<String>) -> Unit = {
            it.clear()
            it.add(ClientAuthenticationMethod.NONE.value)
        }
        metadata
            .clientRegistrationEndpoint(address.issuer + ClientRegistrationController.PATH)
            .scopes { it.addAll(McpScope.VALUES) }
            .grantTypes {
                it.clear()
                it.addAll(listOf(AuthorizationGrantType.AUTHORIZATION_CODE.value, AuthorizationGrantType.REFRESH_TOKEN.value))
            }.tokenEndpointAuthenticationMethods(onlyPublicClients)
            .tokenRevocationEndpointAuthenticationMethods(onlyPublicClients)
            .claim("authorization_response_iss_parameter_supported", true)
            .claims { UNUSED_FEATURES.forEach(it::remove) }
        if (properties.clientMetadataHosts.isNotEmpty()) metadata.claim("client_id_metadata_document_supported", true)
    }

    /** Consent belongs to one access and is stored with it. */
    private object NoRememberedConsent : OAuth2AuthorizationConsentService {
        override fun save(authorizationConsent: OAuth2AuthorizationConsent) = Unit

        override fun remove(authorizationConsent: OAuth2AuthorizationConsent) = Unit

        override fun findById(registeredClientId: String, principalName: String): OAuth2AuthorizationConsent? = null
    }

    private companion object {
        const val RESOURCE_METADATA_PATH = "/.well-known/oauth-protected-resource"

        /** Defaults of Spring Security that this server does not support. */
        val UNUSED_FEATURES = listOf(
            OAuth2AuthorizationServerMetadataClaimNames.JWKS_URI,
            OAuth2AuthorizationServerMetadataClaimNames.INTROSPECTION_ENDPOINT,
            OAuth2AuthorizationServerMetadataClaimNames.INTROSPECTION_ENDPOINT_AUTH_METHODS_SUPPORTED,
            OAuth2AuthorizationServerMetadataClaimNames.TLS_CLIENT_CERTIFICATE_BOUND_ACCESS_TOKENS,
            OAuth2AuthorizationServerMetadataClaimNames.DPOP_SIGNING_ALG_VALUES_SUPPORTED
        )
    }
}
