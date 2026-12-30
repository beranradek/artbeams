package org.xbery.artbeams.activitylog.domain

import org.xbery.artbeams.common.repository.IdentifiedEntity
import java.time.Instant

/**
 * User activity log entry for tracking user actions.
 *
 * @author Radek Beran
 */
data class UserActivityLog(
    override val id: String,
    val userId: String,
    val actionType: ActionType,
    val actionTime: Instant,
    val entityType: EntityType?,
    val entityId: String?,
    val ipAddress: String?,
    val userAgent: String?,
    val details: String?,
    /** Who did it in the name of the user, for example an AI agent. Null: the user. */
    val impersonator: String? = null
) : IdentifiedEntity

/**
 * Types of user actions that can be logged.
 */
enum class ActionType(
    val value: String
) {
    /** User logged into member section */
    LOGIN("LOGIN"),

    /** User logged out */
    LOGOUT("LOGOUT"),

    /** Order was created */
    ORDER_CREATED("ORDER_CREATED"),

    /** Payment was confirmed for an order */
    PAYMENT_CONFIRMED("PAYMENT_CONFIRMED"),

    /** Product was downloaded (free or paid) */
    PRODUCT_DOWNLOADED("PRODUCT_DOWNLOADED"),

    /** User accessed member section page */
    MEMBER_ACCESS("MEMBER_ACCESS"),

    /** Profile was updated */
    PROFILE_UPDATED("PROFILE_UPDATED"),

    /** Password was changed */
    PASSWORD_CHANGED("PASSWORD_CHANGED"),

    /** Account was deleted (GDPR) */
    ACCOUNT_DELETED("ACCOUNT_DELETED"),

    /** Administrator repeated a step that follows a payment, e.g. sent the access e-mail again */
    POST_PAYMENT_STEP_REPEATED("POST_PAYMENT_STEP_REPEATED"),

    /** Content of the website was created in the administration, now recorded only for AI agents */
    CONTENT_CREATED("CONTENT_CREATED"),

    /** Content of the website was changed in the administration, now recorded only for AI agents */
    CONTENT_UPDATED("CONTENT_UPDATED"),

    /** User allowed an AI agent to work in the user's name */
    AGENT_ACCESS_GRANTED("AGENT_ACCESS_GRANTED"),

    /** Access of an AI agent was ended in the administration */
    AGENT_ACCESS_REVOKED("AGENT_ACCESS_REVOKED");

    companion object {
        fun fromValue(value: String): ActionType? = entries.find { it.value == value }
    }
}

/**
 * Types of entities that activities can be related to.
 */
enum class EntityType(
    val value: String
) {
    /** Activity relates to an order */
    ORDER("ORDER"),

    /** Activity relates to a product */
    PRODUCT("PRODUCT"),

    /** Activity relates to a user */
    USER("USER"),

    /** Activity relates to an article */
    ARTICLE("ARTICLE"),

    /** Activity relates to a file in the media gallery */
    MEDIA("MEDIA"),

    /** Activity relates to a text of the website */
    LOCALISATION("LOCALISATION"),

    /** Activity relates to a frequently asked question */
    FAQ("FAQ"),

    /** Activity relates to a testimonial */
    TESTIMONIAL("TESTIMONIAL"),

    /** Activity relates to a course */
    COURSE("COURSE"),

    /** Activity relates to an e-mail template */
    EMAIL_TEMPLATE("EMAIL_TEMPLATE"),

    /** Activity relates to an e-mail workflow */
    EMAIL_WORKFLOW("EMAIL_WORKFLOW");

    companion object {
        fun fromValue(value: String): EntityType? = entries.find { it.value == value }
    }
}
