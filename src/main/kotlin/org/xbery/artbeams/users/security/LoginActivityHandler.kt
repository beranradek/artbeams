package org.xbery.artbeams.users.security

import org.slf4j.LoggerFactory
import org.springframework.security.core.Authentication
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler
import org.springframework.stereotype.Component
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.activitylog.service.UserActivityLogService
import org.xbery.artbeams.common.http.storedUserAgent
import org.xbery.artbeams.common.tasks.service.BackgroundTaskErrors
import org.xbery.artbeams.users.repository.UserRepository
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse

/**
 * Custom authentication success handler that logs user login activities.
 *
 * @author Radek Beran
 */
@Component
class LoginActivityHandler(
    private val activityLogService: UserActivityLogService,
    private val userRepository: UserRepository
) : SavedRequestAwareAuthenticationSuccessHandler() {

    // Note: Using a different name than the parent class's 'logger' field to avoid hiding
    private val log = LoggerFactory.getLogger(javaClass)

    override fun onAuthenticationSuccess(
        request: HttpServletRequest,
        response: HttpServletResponse,
        authentication: Authentication
    ) {
        // Log the login activity
        try {
            val principal = authentication.name
            // Principal format is "userId:login" from LoginVerificationServiceImpl
            val userId = principal.substringBefore(":")

            val user = userRepository.findById(userId)

            if (user != null) {
                activityLogService.logActivity(
                    userId = user.id,
                    actionType = ActionType.LOGIN,
                    entityType = EntityType.USER,
                    entityId = user.id,
                    ipAddress = request.remoteAddr,
                    userAgent = request.storedUserAgent()
                )
                log.debug("Logged login activity for user $userId")
            } else {
                log.warn("User $userId was not found after login")
            }
        } catch (e: Exception) {
            log.error("Failed to log login activity: ${BackgroundTaskErrors.describe(e)}")
            // Don't fail the login if activity logging fails
        }

        // Continue with default behavior (redirect to saved request or default success URL)
        super.onAuthenticationSuccess(request, response, authentication)
    }
}
