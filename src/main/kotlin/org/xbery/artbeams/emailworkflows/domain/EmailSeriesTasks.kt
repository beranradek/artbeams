package org.xbery.artbeams.emailworkflows.domain

import org.xbery.artbeams.common.tasks.domain.BackgroundTask
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskKind
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskOwner

/** Background tasks of e-mail workflows (series) in the shared queue. */
object EmailSeriesTasks {
    /** Start of workflow runs after a download or acquisition of a free product, see [EmailSeriesStart]. */
    val START = BackgroundTaskKind("EMAIL_SERIES_START", BackgroundTaskKind.PRIORITY_DEFAULT)

    /** One e-mail. The key is the delivery ID, the owner is the workflow run. */
    val DELIVERY = BackgroundTaskKind("EMAIL_SERIES_DELIVERY", BackgroundTaskKind.PRIORITY_DEFAULT)

    /** E-mail for the administrator with finally failed deliveries of one day. The key is the day (ISO date). */
    val FAILURE_SUMMARY = BackgroundTaskKind("EMAIL_SERIES_FAILURE_SUMMARY", BackgroundTaskKind.PRIORITY_DEFAULT)

    fun ownerOfRun(runId: String) = BackgroundTaskOwner("EMAIL_SERIES_RUN", runId)
}

/** Request to start active workflows of the product, stored as a task [EmailSeriesTasks.START]. */
data class EmailSeriesStart(
    val trigger: EmailWorkflowTrigger,
    val consentBasis: EmailWorkflowConsentBasis,
    val userId: String,
    val productId: String,
    /** See [EmailWorkflowRun.triggerKey]. */
    val triggerKey: String
) {
    val taskKey: String get() = listOf(trigger.name, consentBasis.name, productId, triggerKey).joinToString(SEPARATOR)

    val taskOwner: BackgroundTaskOwner get() = BackgroundTaskOwner(OWNER_TYPE_USER, userId)

    companion object {
        private const val SEPARATOR = ":"
        private const val OWNER_TYPE_USER = "USER"

        fun productIdOf(taskKey: String): String = taskKey.split(SEPARATOR)[2]

        fun of(task: BackgroundTask): EmailSeriesStart {
            val (trigger, consentBasis, productId, triggerKey) = task.key.split(SEPARATOR)
            return EmailSeriesStart(
                EmailWorkflowTrigger.valueOf(trigger),
                EmailWorkflowConsentBasis.valueOf(consentBasis),
                requireNotNull(task.owner).id,
                productId,
                triggerKey
            )
        }
    }
}

/** Finally failed deliveries of the same e-mail (or starts of series) with the same reason, without data of recipients. */
data class FailedEmailSeriesDeliveries(
    val productTitle: String,
    /** Null when the start of the series failed, so none of its e-mails was planned. */
    val workflowName: String?,
    /** Null when the start of the series failed. */
    val templateKey: String?,
    val reason: String,
    val count: Int
)

/** Where a delivery comes from, for administration. */
data class EmailSeriesDeliveryOrigin(
    val workflowId: String,
    val workflowName: String,
    val templateKey: String,
    val userId: String
)
