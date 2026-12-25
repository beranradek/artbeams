package org.xbery.artbeams.common.tasks.job

import org.slf4j.LoggerFactory
import org.springframework.core.task.TaskRejectedException
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionalEventListener
import org.xbery.artbeams.common.tasks.service.BackgroundTaskAddedEvent

/** Starts the processing of new tasks after the transaction that added them. */
@Component
class BackgroundTaskListener(
    private val job: BackgroundTaskJob
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @TransactionalEventListener(fallbackExecution = true)
    fun onTaskAdded(@Suppress("UNUSED_PARAMETER") event: BackgroundTaskAddedEvent) {
        try {
            job.processNow()
        } catch (e: TaskRejectedException) {
            logger.warn("Background tasks will be processed by the next scheduled run: {}", e.message)
        }
    }
}
