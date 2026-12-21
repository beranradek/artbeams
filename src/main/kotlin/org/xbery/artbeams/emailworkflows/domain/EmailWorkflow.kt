package org.xbery.artbeams.emailworkflows.domain

import org.xbery.artbeams.common.assets.domain.AssetAttributes
import java.time.LocalTime
import java.time.ZoneId

/** Event that starts a workflow run for a user and product. */
enum class EmailWorkflowTrigger {
    /** Product was acquired (free product confirmed or paid order). One run per order item. */
    ACQUISITION,

    /** Product was downloaded ("e-mail series"). One run per user. */
    DOWNLOAD
}

data class EmailWorkflow(
    val common: AssetAttributes,
    val productId: String,
    val name: String,
    val active: Boolean,
    val steps: List<EmailWorkflowStep>,
    val trigger: EmailWorkflowTrigger = EmailWorkflowTrigger.ACQUISITION,
    val timeZone: ZoneId = DEFAULT_TIME_ZONE
) {
    val id: String get() = common.id

    companion object {
        val DEFAULT_TIME_ZONE: ZoneId = ZoneId.of("Europe/Prague")
    }
}

/**
 * One e-mail of a workflow.
 * With [sendTime], the e-mail is sent on the [delayDays]-th day after the trigger at this local time
 * (fixed time mode). Without it, it is sent [delayDays] days and [delayMinutes] minutes after the trigger.
 */
data class EmailWorkflowStep(
    val id: String,
    val emailTemplateId: String,
    val order: Int,
    val delayMinutes: Int,
    val delayDays: Int = 0,
    val sendTime: LocalTime? = null
) {
    init {
        require(order >= 0)
        require(delayMinutes >= 0)
        require(delayDays in 0..MAX_DELAY_DAYS)
        require(sendTime == null || delayMinutes == 0) { "Delay in minutes cannot be combined with a fixed send time" }
    }

    companion object {
        const val MAX_DELAY_DAYS = 3650
    }
}

data class EmailWorkflowRun(
    val id: String,
    val workflowId: String,
    val userId: String,
    val productId: String,
    /** Order item ID for [EmailWorkflowTrigger.ACQUISITION], user ID for [EmailWorkflowTrigger.DOWNLOAD]. */
    val triggerKey: String,
    val unsubscribeToken: String
)

/** Run identified by its unsubscribe token, with data for the public unsubscribe page. */
data class EmailWorkflowRunInfo(
    val id: String,
    val productTitle: String,
    val cancelled: Boolean
)

/** A leased outbox entry. A lease prevents concurrent schedulers from sending it twice. */
data class PendingEmailWorkflowDelivery(
    val id: String,
    val recipientEmail: String?,
    val recipientLogin: String?,
    val templateKey: String,
    val firstName: String,
    val lastName: String,
    val productTitle: String,
    val attempts: Int = 1,
    val unsubscribeToken: String = "",
    val sendTime: LocalTime? = null,
    val timeZone: ZoneId? = null
)
