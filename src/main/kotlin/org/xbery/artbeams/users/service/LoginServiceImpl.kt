package org.xbery.artbeams.users.service

import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.stereotype.Service
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.activitylog.service.UserActivityLogService
import org.xbery.artbeams.common.http.storedUserAgent
import org.xbery.artbeams.common.tasks.service.BackgroundTaskErrors
import org.xbery.artbeams.systemevents.domain.SystemEventType
import org.xbery.artbeams.systemevents.service.SystemEventLogService
import org.xbery.artbeams.users.domain.User
import org.xbery.artbeams.users.repository.RoleRepository
import org.xbery.artbeams.users.repository.UserRepository
import jakarta.servlet.http.HttpServletRequest

/**
 * Implementation of [LoginService].
 * @author Radek Beran
 */
@Service
open class LoginServiceImpl(
    private val userRepository: UserRepository,
    private val roleRepository: RoleRepository,
    private val cmsAuthenticationProvider: CmsAuthenticationProvider,
    private val activityLogService: UserActivityLogService,
    private val systemEventLogService: SystemEventLogService
) : AbstractLoginService(),
    LoginService {
    private val logger: Logger = LoggerFactory.getLogger(javaClass)

    override fun loginUser(user: User, plainPassword: String, request: HttpServletRequest) {
        // Implemented based on:
        // https://www.baeldung.com/manually-set-user-authentication-spring-security:
        val roles = roleRepository.findRolesOfUser(user.id)
        val token = createAuthenticationToken(user.copy(roles = roles), plainPassword)
        val authentication = cmsAuthenticationProvider.authenticate(token)

        if (authentication != null && authentication.isAuthenticated) {
            storeAuthenticated(authentication, request)
            logger.info("User ${user.id} was logged in")

            // Log user activity
            try {
                activityLogService.logActivity(
                    userId = user.id,
                    actionType = ActionType.LOGIN,
                    entityType = EntityType.USER,
                    entityId = user.id,
                    ipAddress = request.remoteAddr,
                    userAgent = request.storedUserAgent()
                )
            } catch (e: Exception) {
                logger.error("Failed to log login activity for user ${user.id}: ${BackgroundTaskErrors.describe(e)}")
            }
        } else {
            logger.error("Authentication failed for user ${user.id}")
            systemEventLogService.logWarn(
                ctx = null,
                eventType = SystemEventType.LOGIN_FAILED,
                message = "Authentication failed for userId=${user.id}",
                request = request,
                entityType = EntityType.USER.value,
                entityId = user.id,
                userId = user.id
            )
        }
    }

    override fun getLoggedUser(request: HttpServletRequest): User? {
        val token = request.userPrincipal
        return if (token is UsernamePasswordAuthenticationToken) {
            // authorities contain names of roles
            // val authorities = if (token.getAuthorities != null) token.getAuthorities() else setOf<GrantedAuthority>()
            val principalParts = token.getName().split(LoginVerificationServiceImpl.PRINCIPAL_SEPARATOR)
            if (principalParts.size >= 2) {
                val userId = principalParts[0]
                val user = userRepository.findById(userId)
                if (user != null) {
                    val roles = roleRepository.findRolesOfUser(user.id)
                    user.copy(roles = roles)
                } else {
                    null
                }
            } else {
                null
            }
        } else {
            null
        }
    }

    fun createAuthenticationToken(user: User, plainPassword: String): UsernamePasswordAuthenticationToken =
        UsernamePasswordAuthenticationToken(
            user.login,
            plainPassword,
            user.roles.map { role -> SimpleGrantedAuthority(role.name) }
        )
}
