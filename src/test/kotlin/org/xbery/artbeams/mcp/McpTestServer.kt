package org.xbery.artbeams.mcp

import io.mockk.every
import io.mockk.mockk
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.mock.env.MockPropertySource
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.mock.web.MockHttpSession
import org.springframework.mock.web.MockServletContext
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextImpl
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext
import org.springframework.web.util.UriComponentsBuilder
import org.xbery.artbeams.activitylog.repository.UserActivityLogRepository
import org.xbery.artbeams.activitylog.repository.mapper.UserActivityLogMapper
import org.xbery.artbeams.activitylog.repository.mapper.UserActivityLogUnmapper
import org.xbery.artbeams.activitylog.service.UserActivityLogService
import org.xbery.artbeams.activitylog.service.UserActivityLogServiceImpl
import org.xbery.artbeams.articles.ArticleTestServices
import org.xbery.artbeams.articles.service.ArticleEditorService
import org.xbery.artbeams.blocks.service.BlockSamples
import org.xbery.artbeams.categories.repository.CategoryRepository
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.freemarker.FreeMarkerTestConfiguration
import org.xbery.artbeams.common.json.ObjectMappers
import org.xbery.artbeams.common.markdown.MarkdownConverter
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.config.SecurityConfig
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.courses.repository.CourseRepository
import org.xbery.artbeams.courses.service.CourseService
import org.xbery.artbeams.emailtemplates.service.EmailTemplateService
import org.xbery.artbeams.emailworkflows.service.EmailWorkflowService
import org.xbery.artbeams.faq.service.FaqService
import org.xbery.artbeams.jooq.schema.tables.references.AGENT_AUTHORIZATIONS
import org.xbery.artbeams.jooq.schema.tables.references.AGENT_CLIENTS
import org.xbery.artbeams.jooq.schema.tables.references.PRODUCTS
import org.xbery.artbeams.jooq.schema.tables.references.USER_ACTIVITY_LOG
import org.xbery.artbeams.jooq.schema.tables.references.USER_ROLE
import org.xbery.artbeams.localisation.repository.LocalisationRepository
import org.xbery.artbeams.localisation.service.LocalisationService
import org.xbery.artbeams.media.repository.MediaRepository
import org.xbery.artbeams.products.repository.ProductRepository
import org.xbery.artbeams.products.repository.mapper.ProductMapper
import org.xbery.artbeams.products.repository.mapper.ProductUnmapper
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.products.service.ProductServiceImpl
import org.xbery.artbeams.testimonials.service.TestimonialService
import org.xbery.artbeams.users.repository.RoleRepository
import org.xbery.artbeams.users.repository.UserRepository
import org.xbery.artbeams.users.repository.mapper.RoleMapper
import org.xbery.artbeams.users.repository.mapper.RoleUnmapper
import org.xbery.artbeams.users.repository.mapper.UserMapper
import org.xbery.artbeams.users.repository.mapper.UserUnmapper
import org.xbery.artbeams.users.security.LoginActivityHandler
import org.xbery.artbeams.users.service.LoginService
import org.xbery.artbeams.web.filter.ContentSecurityPolicyServletFilter
import tools.jackson.databind.JsonNode
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import jakarta.servlet.Filter
import jakarta.servlet.http.HttpServletRequest

/** Tokens of an agent. */
class AgentTokens(
    val clientId: String,
    val access: String,
    val refresh: String
)

/** Result of a tool. */
class ToolAnswer(
    val isError: Boolean,
    val data: JsonNode
)

/**
 * The MCP server with real security rules, OAuth, articles, users and audit over a throwaway database. Other parts of the application
 * are mocks. Users have the names of their roles: `admin`, `redactor`, `member`.
 */
class McpTestServer(
    vararg settings: Pair<String, String>
) : AutoCloseable {
    val database = TestDatabase()
    val articles = ArticleTestServices(database)
    val context: AnnotationConfigWebApplicationContext
    val mockMvc: MockMvc

    /** Reason: the number of registrations from one address is limited. */
    private var registrations = 1

    init {
        current = this
        database.dataSource.connection.use { connection ->
            val sql = ROLES.joinToString("") { role ->
                "INSERT INTO roles VALUES ('$role', now(), 'x', now(), 'x', '$role');" +
                    "INSERT INTO users (id, created, created_by, modified, modified_by, login, password, first_name, last_name, email) " +
                    "VALUES ('$role', now(), 'x', now(), 'x', '$role', 'secret-hash', 'Jana', 'Test', '$role@example.com');"
            }
            connection.createStatement().execute(sql)
        }
        context = AnnotationConfigWebApplicationContext().apply {
            servletContext = MockServletContext()
            val properties = mapOf("mcp.enabled" to "true", "mcp.base-url" to BASE_URL, "mcp.redirect-hosts" to "claude.ai") + settings
            environment.propertySources.addFirst(MockPropertySource("test").apply { properties.forEach(::setProperty) })
            register(TestConfig::class.java)
            refresh()
        }
        mockMvc = MockMvcBuilders
            .webAppContextSetup(context)
            .addFilters<DefaultMockMvcBuilder>(ContentSecurityPolicyServletFilter(), context.getBean("springSecurityFilterChain", Filter::class.java))
            .build()
        reset()
    }

    /** Deletes articles, products, agents and records, and gives users back their roles. */
    fun reset() {
        articles.reset()
        // Reason: Spring Security compares the validity of tokens with the real time.
        articles.clock.now = Instant.now().truncatedTo(ChronoUnit.MILLIS)
        listOf(AGENT_AUTHORIZATIONS, AGENT_CLIENTS, USER_ACTIVITY_LOG, USER_ROLE, PRODUCTS).forEach { database.dsl.deleteFrom(it).execute() }
        ROLES.forEach {
            database.dsl
                .insertInto(USER_ROLE)
                .values(it, it)
                .execute()
        }
    }

    fun session(role: String?) = MockHttpSession(context.servletContext).apply {
        role?.let {
            val token = UsernamePasswordAuthenticationToken("$it:$it", null, listOf(SimpleGrantedAuthority(it)))
            setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, SecurityContextImpl(token))
        }
    }

    fun call(request: MockHttpServletRequestBuilder): MockHttpServletResponse =
        mockMvc
            .perform(request)
            .andReturn()
            .response
            .apply { characterEncoding = "UTF-8" }

    fun register(redirectUri: String = REDIRECT_URI, ipAddress: String = "10.0.0.${registrations++}"): MockHttpServletResponse = call(
        post("/oauth2/register")
            .contentType("application/json")
            .content("""{"client_name":"Test agent","redirect_uris":["$redirectUri"]}""")
            .remoteAddress(ipAddress)
    )

    fun registeredClient(): String = json(register()).path("client_id").stringValue()

    /** First step of the login: the request of the agent opened in the browser of the user. */
    fun authorize(clientId: String, session: MockHttpSession, vararg changes: Pair<String, String?>): MockHttpServletResponse {
        val parameters = mapOf(
            "response_type" to "code",
            "client_id" to clientId,
            "redirect_uri" to REDIRECT_URI,
            "scope" to "articles:read articles:write",
            "state" to "client-state",
            "code_challenge" to challenge(VERIFIER),
            "code_challenge_method" to "S256",
            "resource" to RESOURCE
        ) + changes
        val request = get("/oauth2/authorize").session(session)
        parameters.forEach { (name, value) -> if (value != null) request.queryParam(name, value) }
        return call(request)
    }

    /** The user allows [scopes] on the consent page. @return address to which the browser goes */
    fun allow(clientId: String, session: MockHttpSession, consentUrl: String, vararg scopes: String): String {
        val state = parameter(consentUrl, "state")
        val request = post("/oauth2/authorize").session(session).param("client_id", clientId).param("state", state)
        scopes.forEach { request.param("scope", it) }
        return call(request).redirectedUrl.orEmpty()
    }

    fun code(clientId: String, role: String, scope: String): String {
        val session = session(role)
        val consentUrl = requireNotNull(authorize(clientId, session, "scope" to scope).redirectedUrl)
        return parameter(allow(clientId, session, consentUrl, *scope.split(" ").toTypedArray()), "code")
    }

    fun token(vararg parameters: Pair<String, String>): MockHttpServletResponse {
        val request = post("/oauth2/token")
        parameters.forEach { (name, value) -> request.param(name, value) }
        return call(request)
    }

    fun redeem(clientId: String, code: String, verifier: String = VERIFIER, redirectUri: String = REDIRECT_URI): MockHttpServletResponse = token(
        "grant_type" to "authorization_code",
        "client_id" to clientId,
        "code" to code,
        "redirect_uri" to redirectUri,
        "code_verifier" to verifier,
        "resource" to RESOURCE
    )

    fun refresh(clientId: String, refreshToken: String): MockHttpServletResponse =
        token("grant_type" to "refresh_token", "client_id" to clientId, "refresh_token" to refreshToken)

    /** Whole login of an agent. */
    fun connect(role: String, scope: String = ALL_SCOPES): AgentTokens {
        val clientId = registeredClient()
        return tokens(clientId, redeem(clientId, code(clientId, role, scope)))
    }

    fun tokens(clientId: String, response: MockHttpServletResponse): AgentTokens {
        check(response.status == 200) { "${response.status} ${response.contentAsString}" }
        val body = json(response)
        return AgentTokens(clientId, body.path("access_token").stringValue(), body.path("refresh_token").stringValue())
    }

    fun rpc(accessToken: String?, method: String, params: Any = emptyMap<String, Any>()): MockHttpServletResponse {
        val body = ObjectMappers.DEFAULT_MAPPER.writeValueAsString(mapOf("jsonrpc" to "2.0", "id" to 1, "method" to method, "params" to params))
        val request = post("/mcp").contentType("application/json").content(body)
        accessToken?.let { request.header("Authorization", "Bearer $it") }
        return call(request)
    }

    fun toolNames(accessToken: String): List<String> =
        json(rpc(accessToken, "tools/list"))
            .path("result")
            .path("tools")
            .values()
            .map { it.path("name").stringValue() }

    fun callTool(accessToken: String, name: String, vararg arguments: Pair<String, Any?>): ToolAnswer {
        val result = json(rpc(accessToken, "tools/call", mapOf("name" to name, "arguments" to arguments.toMap()))).path("result")
        val text = result
            .path("content")
            .path(0)
            .path("text")
            .stringValue()
        return ToolAnswer(result.path("isError").booleanValue(), ObjectMappers.DEFAULT_MAPPER.readTree(text))
    }

    fun json(response: MockHttpServletResponse): JsonNode = ObjectMappers.DEFAULT_MAPPER.readTree(response.contentAsByteArray)

    fun parameter(url: String, name: String): String =
        requireNotNull(
            UriComponentsBuilder
                .fromUriString(url)
                .build()
                .queryParams
                .getFirst(name)
        ) { "No $name in $url" }.let {
            java.net.URLDecoder.decode(it, Charsets.UTF_8)
        }

    override fun close() {
        context.close()
        database.close()
    }

    @Configuration
    @ComponentScan("org.xbery.artbeams.mcp")
    @Import(FreeMarkerTestConfiguration::class, SecurityConfig::class)
    open class TestConfig {
        private val services = current.articles
        private val dsl = current.database.dsl
        private val roles = RoleRepository(dsl, RoleMapper(), RoleUnmapper())

        @Bean
        open fun clock(): Clock = services.clock

        @Bean
        open fun dslContext() = dsl

        @Bean
        open fun userRepository() = UserRepository(dsl, UserMapper(), UserUnmapper(), roles)

        @Bean
        open fun activityLogService(): UserActivityLogService =
            UserActivityLogServiceImpl(UserActivityLogRepository(dsl, UserActivityLogMapper(), UserActivityLogUnmapper(), services.clock))

        @Bean
        open fun loginActivityHandler(): LoginActivityHandler = mockk(relaxed = true)

        @Bean
        open fun components(users: UserRepository): ControllerComponents {
            val loginService = mockk<LoginService> {
                every { getLoggedUser(any()) } answers {
                    firstArg<HttpServletRequest>().userPrincipal?.name?.let { users.findByIdWithRoles(it.substringBefore(":")) }
                }
            }
            val localisations = mockk<LocalisationRepository> {
                every { getEntries() } returns FreeMarkerTestConfiguration.defaultLocalisations()
                every { getLoadedEntries() } returns FreeMarkerTestConfiguration.defaultLocalisations()
            }
            return ControllerComponents(
                loginService,
                mockk(),
                localisations,
                mockk { every { findByKey(any()) } returns null },
                mockk(),
                mockk { every { findCategories() } returns emptyList() }
            )
        }

        @Bean
        open fun appConfig(): AppConfig = services.appConfig

        @Bean
        open fun articleService() = services.articleService

        @Bean
        open fun articleEditorService() = ArticleEditorService(services.articleService, services.articleRepository)

        @Bean
        open fun articleHistoryService() = services.historyService

        @Bean
        open fun articleBlocksService() = services.articleBlocksService

        @Bean
        open fun markdownConverter() = MarkdownConverter()

        @Bean
        open fun blockSamples(): BlockSamples = mockk { every { samples } returns emptyList() }

        @Bean
        open fun categoryRepository(): CategoryRepository = mockk { every { findCategories() } returns emptyList() }

        @Bean
        open fun courseRepository(): CourseRepository = mockk { every { findAll() } returns emptyList() }

        @Bean
        open fun courseService(): CourseService = mockk(relaxed = true)

        @Bean
        open fun mediaRepository(): MediaRepository = mockk(relaxed = true)

        @Bean
        open fun localisationService(): LocalisationService = mockk(relaxed = true)

        @Bean
        open fun productService(products: ProductRepository): ProductService =
            ProductServiceImpl(products, services.articleRepository, services.searchIndexer, services.eventPublisher)

        @Bean
        open fun productRepository() = ProductRepository(dsl, ProductMapper(), ProductUnmapper())

        @Bean
        open fun faqService(): FaqService = mockk(relaxed = true)

        @Bean
        open fun testimonialService(): TestimonialService = mockk(relaxed = true)

        @Bean
        open fun emailTemplateService(): EmailTemplateService = mockk(relaxed = true)

        @Bean
        open fun emailWorkflowService(): EmailWorkflowService = mockk(relaxed = true)
    }

    companion object {
        const val BASE_URL = "https://www.example.com"
        const val RESOURCE = "$BASE_URL/mcp"
        const val REDIRECT_URI = "http://localhost:5555/callback"
        const val VERIFIER = "a-verifier-that-is-long-enough-for-the-specification-0123456789"
        const val ALL_SCOPES = "articles:read articles:write media:read media:write localisations:read localisations:write " +
            "products:read products:write courses:read courses:write emails:read emails:write"
        private val ROLES = listOf("admin", "redactor", "member")
        private lateinit var current: McpTestServer

        fun challenge(verifier: String): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
    }
}
