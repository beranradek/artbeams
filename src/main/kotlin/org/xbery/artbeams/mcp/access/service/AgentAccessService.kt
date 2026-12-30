package org.xbery.artbeams.mcp.access.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.activitylog.service.UserActivityLogService
import org.xbery.artbeams.common.error.requireFound
import org.xbery.artbeams.mcp.access.domain.AgentAuthorization
import org.xbery.artbeams.mcp.access.repository.AgentAuthorizationRepository
import org.xbery.artbeams.users.domain.CommonRoles
import org.xbery.artbeams.users.domain.User
import java.time.Clock

/**
 * Overview and end of access of agents. It exists also when the MCP server is switched off, so that a change of a password
 * or a deleted account always ends the access.
 * @author Radek Beran
 */
@Service
class AgentAccessService(
    private val authorizationRepository: AgentAuthorizationRepository,
    private val activityLogService: UserActivityLogService,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    /** Agents that the user can see: own ones, an administrator sees agents of all users. */
    fun findAgents(user: User): List<AgentAuthorization> =
        authorizationRepository.findActive(if (isAdmin(user)) null else user.id, clock.instant())

    /** Ends the access of the agent at once. */
    fun revoke(authorizationId: String, user: User) {
        val authorization = requireFound(
            authorizationRepository.findById(authorizationId)?.takeIf { isAdmin(user) || it.userId == user.id }
        ) { "Access of the agent $authorizationId was not found" }
        authorizationRepository.delete(authorization.id)
        logger.info("Access of agent ${authorization.id} of user ${authorization.userId} was revoked by user ${user.id}")
        activityLogService.logActivity(
            userId = user.id,
            actionType = ActionType.AGENT_ACCESS_REVOKED,
            entityType = EntityType.USER,
            entityId = authorization.userId,
            details = "client=${authorization.clientName}"
        )
    }

    /** Ends the access of all agents of the user, for example after a change of the password. */
    fun revokeAll(userId: String) {
        val revoked = authorizationRepository.deleteByUser(userId)
        if (revoked > 0) logger.info("Access of $revoked agents of user $userId was revoked")
    }

    private fun isAdmin(user: User): Boolean = CommonRoles.ADMIN.roleName in user.roleNames
}
