package org.xbery.artbeams.common.seo

import org.xbery.artbeams.admin.controller.AdminHomeController.Companion.ADMIN_SECTION_PATH
import org.xbery.artbeams.common.health.controller.HealthController
import org.xbery.artbeams.emailworkflows.service.EmailSeriesMessage
import org.xbery.artbeams.members.controller.MemberSectionController.Companion.MEMBER_SECTION_PATH
import org.xbery.artbeams.users.password.controller.PasswordRecoveryController.Companion.PASSWORD_RECOVERY_PATH
import org.xbery.artbeams.users.password.controller.PasswordSetupController.Companion.PASSWORD_SETUP_PATH

/**
 * Utility pages that search engines must not show in results: search, login, password pages, order and
 * subscription steps, administration, member section and health check.
 * @author Radek Beran
 */
object NoIndexPages {
    const val ROBOTS_DIRECTIVES = "noindex, follow"

    private val SECTIONS = listOf(
        "/search",
        "/login",
        "/logout",
        "/accessDenied",
        "/news",
        "/comments",
        "/api",
        "/oauth2",
        HealthController.PATH,
        ADMIN_SECTION_PATH,
        MEMBER_SECTION_PATH,
        PASSWORD_RECOVERY_PATH,
        PASSWORD_SETUP_PATH,
        EmailSeriesMessage.UNSUBSCRIBE_PATH
    )

    /** Steps under the product detail, e.g. /produkt/{slug}/potvrzeni. */
    private val PRODUCT_STEP = Regex("^/produkt/[^/]+/.+$")

    /** Articles with texts of the product and newsletter steps are reachable also under their own slugs. */
    private val STEP_ARTICLE = Regex("^(/a)?/([^/]+-(potvrzeni|odeslano|objednavka|podekovani|doruceni)|news-confirmation|news-confirmed)$")

    /**
     * @param path request path without context path and query string
     */
    fun contains(path: String): Boolean {
        val normalizedPath = path.trimEnd('/')
        return SECTIONS.any { normalizedPath == it || normalizedPath.startsWith("$it/") } ||
            PRODUCT_STEP.matches(normalizedPath) ||
            STEP_ARTICLE.matches(normalizedPath)
    }
}
