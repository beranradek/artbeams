package org.xbery.artbeams.emailworkflows.service

import org.springframework.stereotype.Service
import org.xbery.artbeams.common.tasks.domain.BackgroundTask
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskKind
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskResult
import org.xbery.artbeams.common.tasks.service.BackgroundTaskHandler
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesStart
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesTasks

/** Starts e-mail series that were requested by a download or acquisition of a product. */
@Service
class EmailSeriesStartHandler(
    private val triggerService: EmailWorkflowTriggerService
) : BackgroundTaskHandler {
    override val kinds: Set<BackgroundTaskKind> = setOf(EmailSeriesTasks.START)

    override fun execute(task: BackgroundTask): BackgroundTaskResult =
        if (triggerService.start(EmailSeriesStart.of(task))) {
            BackgroundTaskResult.Done
        } else {
            BackgroundTaskResult.Cancelled("Order was refunded")
        }
}
