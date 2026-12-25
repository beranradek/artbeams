package org.xbery.artbeams.emailworkflows.service

import org.springframework.stereotype.Service
import org.xbery.artbeams.admin.notification.AdminNotificationService
import org.xbery.artbeams.common.Dates
import org.xbery.artbeams.common.tasks.domain.BackgroundTask
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskKind
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskResult
import org.xbery.artbeams.common.tasks.domain.RetryPolicy
import org.xbery.artbeams.common.tasks.service.BackgroundTaskHandler
import org.xbery.artbeams.common.tasks.service.BackgroundTaskService
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesTasks
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowDeliveryRepository
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private val ZONE: ZoneId = ZoneId.of(Dates.APP_ZONE_ID)

/** Plans one summary e-mail for each day with a finally failed delivery or start of a series. A day without a failure has no summary. */
@Service
class EmailSeriesFailureSummaryScheduler(
    private val taskService: BackgroundTaskService
) {
    /** Call it in the transaction that gives the task up. Only the first failure of the day adds the task. */
    fun schedule(failedAt: Instant) {
        val day = failedAt.atZone(ZONE).toLocalDate()
        // Reason: the summary is sent the next morning, so it contains all failures of the day.
        val sendAt = day
            .plusDays(1)
            .atTime(SEND_TIME)
            .atZone(ZONE)
            .toInstant()
        taskService.addOrReopen(EmailSeriesTasks.FAILURE_SUMMARY, day.toString(), firstAttemptAt = sendAt)
    }

    companion object {
        private val SEND_TIME = LocalTime.of(7, 0)
    }
}

/** Sends the summary of finally failed deliveries of one day to the administrator. */
@Service
class EmailSeriesFailureSummaryHandler(
    private val deliveries: EmailWorkflowDeliveryRepository,
    private val adminNotificationService: AdminNotificationService
) : BackgroundTaskHandler {
    override val kinds: Set<BackgroundTaskKind> = setOf(EmailSeriesTasks.FAILURE_SUMMARY)

    // Reason: e-mails of series typically fail finally when the mail service has a long outage, and the summary needs the same service.
    override val retryPolicy: RetryPolicy = RetryPolicy.ONE_MONTH

    override fun execute(task: BackgroundTask): BackgroundTaskResult {
        val day = LocalDate.parse(task.key)
        val from = day.atStartOfDay(ZONE).toInstant()
        val to = day.plusDays(1).atStartOfDay(ZONE).toInstant()
        val failures = deliveries.findFinallyFailedStarts(from, to) + deliveries.findFinallyFailed(from, to)
        if (failures.isEmpty()) return BackgroundTaskResult.Cancelled("All failures were solved")
        adminNotificationService.sendEmailSeriesFailureSummary(day, failures)
        return BackgroundTaskResult.Done
    }
}
