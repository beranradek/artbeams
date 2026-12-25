package org.xbery.artbeams.common.controller

import freemarker.template.Configuration
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.xbery.artbeams.categories.domain.Category
import org.xbery.artbeams.categories.service.CategoryService
import org.xbery.artbeams.common.access.service.UserAccessService
import org.xbery.artbeams.common.context.OperationCtx
import org.xbery.artbeams.common.context.OriginStamp
import org.xbery.artbeams.config.service.ConfigService
import org.xbery.artbeams.localisation.repository.LocalisationRepository
import org.xbery.artbeams.users.domain.User
import org.xbery.artbeams.users.service.LoginService
import java.time.Instant
import jakarta.servlet.http.HttpServletRequest

/**
 * Common controller components.
 * @author Radek Beran
 */
@Service
open class ControllerComponents(
    val loginService: LoginService,
    val userAccessService: UserAccessService,
    val localisationRepository: LocalisationRepository,
    val configService: ConfigService,
    val freemarkerConfig: Configuration,
    private val categoryService: CategoryService
) {
    private val logger: Logger = LoggerFactory.getLogger(this::class.java)

    /** Categories for the footer, which is the same on all pages. */
    open fun findFooterCategories(): List<Category> = try {
        categoryService.findCategories().take(FOOTER_CATEGORIES_LIMIT)
    } catch (e: Exception) {
        // Reason: The footer is also on error pages, it must not replace them with another error.
        logger.error("Categories for footer cannot be loaded: ${e.message}", e)
        emptyList()
    }

    open fun getLoggedUser(request: HttpServletRequest): User? = loginService.getLoggedUser(request)

    open fun getOperationCtx(request: HttpServletRequest): OperationCtx {
        val user = loginService.getLoggedUser(request)
        return OperationCtx(user, OriginStamp(Instant.now(), request.requestURI, user?.login))
    }

    companion object {
        private const val FOOTER_CATEGORIES_LIMIT = 5
    }
}
