package org.xbery.artbeams.mcp.server

import org.springframework.http.HttpMethod
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.Authentication
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.web.access.WebInvocationPrivilegeEvaluator
import org.springframework.stereotype.Component
import org.xbery.artbeams.mcp.access.domain.McpScope
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.users.domain.User
import java.security.Principal

/** Request of the web administration that does the same operation as a tool. */
data class AdminRequest(
    val method: HttpMethod,
    val path: String
) {
    init {
        require(path.startsWith("/admin/")) { "Tools can do only operations of the administration" }
    }
}

/**
 * Decides whether a user can use a tool. There is no list of permissions for agents: the question is whether the user could send
 * the same request in the web administration, and the answer gives Spring Security by the rules in
 * [org.xbery.artbeams.config.SecurityConfig]. A change of these rules is valid for agents too.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class AdminPermissions(
    private val privilegeEvaluator: WebInvocationPrivilegeEvaluator
) {
    fun isAllowed(request: AdminRequest, user: User): Boolean =
        isAllowed(request, UsernamePasswordAuthenticationToken.authenticated(user.id, null, user.roleNames.map(::SimpleGrantedAuthority)))

    /** Whether the user can use at least the basic operation of the scope. */
    fun canUse(scope: McpScope, principal: Principal?): Boolean =
        principal is Authentication && isAllowed(BASIC_REQUESTS.getValue(scope), principal)

    private fun isAllowed(request: AdminRequest, authentication: Authentication): Boolean =
        privilegeEvaluator.isAllowed("", request.path, request.method.name(), authentication)

    private companion object {
        val BASIC_REQUESTS: Map<McpScope, AdminRequest> = mapOf(
            McpScope.ARTICLES_READ to AdminRequests.ARTICLES,
            McpScope.ARTICLES_WRITE to AdminRequests.ARTICLE_SAVE,
            McpScope.MEDIA_READ to AdminRequests.MEDIA,
            McpScope.MEDIA_WRITE to AdminRequests.MEDIA_UPLOAD,
            McpScope.LOCALISATIONS_READ to AdminRequests.LOCALISATIONS,
            McpScope.LOCALISATIONS_WRITE to AdminRequests.LOCALISATION_SAVE,
            McpScope.PRODUCTS_READ to AdminRequests.PRODUCTS,
            McpScope.PRODUCTS_WRITE to AdminRequests.PRODUCT_SAVE,
            McpScope.COURSES_READ to AdminRequests.COURSES,
            McpScope.COURSES_WRITE to AdminRequests.COURSE_SAVE,
            McpScope.EMAILS_READ to AdminRequests.EMAIL_TEMPLATES,
            McpScope.EMAILS_WRITE to AdminRequests.EMAIL_TEMPLATE_ADD
        )
    }
}

/** Requests of the web administration with the same operations as tools. `ID` stands for any id. */
object AdminRequests {
    private const val ID = "id"
    val ARTICLES = get("/admin/articles")
    val ARTICLE_EDIT = get("/admin/articles/$ID/edit")
    val ARTICLE_HISTORY = get("/admin/articles/$ID/history")
    val ARTICLE_HISTORY_VERSION = get("/admin/articles/$ID/history/$ID")
    val ARTICLE_SAVE = post("/admin/articles/save")
    val MEDIA = get("/admin/media")
    val MEDIA_UPLOAD = post("/admin/media/upload")
    val LOCALISATIONS = get("/admin/localisations")
    val LOCALISATION_SAVE = post("/admin/localisations/save")
    val PRODUCTS = get("/admin/products")
    val PRODUCT_SAVE = post("/admin/products/save")
    val FAQS = get("/admin/faqs")
    val FAQ_ADD = post("/admin/faqs/add")
    val FAQ_UPDATE = post("/admin/faqs/$ID/update")
    val TESTIMONIALS = get("/admin/products/$ID/testimonials")
    val TESTIMONIAL_SAVE = post("/admin/products/$ID/testimonials/save")
    val COURSES = get("/admin/courses")
    val COURSE_SAVE = post("/admin/courses/save")
    val EMAIL_TEMPLATES = get("/admin/email-templates")
    val EMAIL_TEMPLATE_ADD = post("/admin/email-templates/add")
    val EMAIL_TEMPLATE_UPDATE = post("/admin/email-templates/$ID/update")
    val EMAIL_WORKFLOWS = get("/admin/email-workflows")
    val EMAIL_WORKFLOW_ADD = post("/admin/email-workflows/add")
    val EMAIL_WORKFLOW_UPDATE = post("/admin/email-workflows/$ID/update")

    private fun get(path: String) = AdminRequest(HttpMethod.GET, path)

    private fun post(path: String) = AdminRequest(HttpMethod.POST, path)
}
