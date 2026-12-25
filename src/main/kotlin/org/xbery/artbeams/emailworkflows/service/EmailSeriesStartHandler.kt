package org.xbery.artbeams.emailworkflows.service

import org.springframework.stereotype.Service
import org.xbery.artbeams.common.tasks.domain.BackgroundTask
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskKind
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskLink
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskResult
import org.xbery.artbeams.common.tasks.service.BackgroundTaskFailure
import org.xbery.artbeams.common.tasks.service.BackgroundTaskHandler
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesStart
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesTasks
import org.xbery.artbeams.systemevents.domain.SystemEventType
import org.xbery.artbeams.systemevents.service.SystemEventLogService

/** Starts e-mail series that were requested by a download or acquisition of a product. */
@Service
class EmailSeriesStartHandler(
    private val triggerService: EmailWorkflowTriggerService,
    private val failureSummary: EmailSeriesFailureSummaryScheduler,
    private val systemEventLogService: SystemEventLogService
) : BackgroundTaskHandler {
    override val kinds: Set<BackgroundTaskKind> = setOf(EmailSeriesTasks.START)

    override fun execute(task: BackgroundTask): BackgroundTaskResult =
        if (triggerService.start(EmailSeriesStart.of(task))) {
            BackgroundTaskResult.Done
        } else {
            BackgroundTaskResult.Cancelled("Order was refunded")
        }

    override fun onGivenUp(task: BackgroundTask) {
        failureSummary.schedule(requireNotNull(task.finishedAt))
    }

    override fun onFailedAttempt(failure: BackgroundTaskFailure) {
        if (failure.nextAttemptAt != null) return
        systemEventLogService.logError(
            ctx = null,
            eventType = SystemEventType.EMAIL_SEND_FAILED,
            message = "E-mail series was not started, no more automatic attempts (attempts: ${failure.task.attempts})",
            throwable = failure.error,
            entityType = "PRODUCT",
            entityId = EmailSeriesStart.productIdOf(failure.task.key),
            userId = failure.task.owner?.id,
            details = failure.reason
        )
    }

    override fun adminLinks(tasks: List<BackgroundTask>): Map<String, List<BackgroundTaskLink>> = tasks.associate { task ->
        val start = EmailSeriesStart.of(task)
        task.id to listOf(
            BackgroundTaskLink("Product", "/admin/products/${start.productId}/edit"),
            BackgroundTaskLink("Customer", "/admin/users/${start.userId}/edit")
        )
    }
}
