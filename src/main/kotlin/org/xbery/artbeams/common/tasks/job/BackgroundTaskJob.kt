package org.xbery.artbeams.common.tasks.job

import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Async
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.xbery.artbeams.common.tasks.repository.BackgroundTaskRepository
import org.xbery.artbeams.common.tasks.service.BackgroundTaskProcessor
import java.time.Clock
import java.time.Duration

@Component
class BackgroundTaskJob(
    private val processor: BackgroundTaskProcessor,
    private val repository: BackgroundTaskRepository,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT30S")
    fun processDue() = processor.processDue()

    /** Processes new tasks at once in the background, so the customer does not wait for the next scheduled run. */
    @Async
    fun processNow() {
        processor.processDue()
    }

    @Scheduled(cron = "0 30 3 * * *")
    fun deleteOldTasks() {
        val deleted = repository.deleteFinishedBefore(clock.instant().minus(RETENTION))
        if (deleted > 0) {
            logger.info("Deleted {} background tasks finished more than {} days ago", deleted, RETENTION.toDays())
        }
    }

    companion object {
        /** Of done and cancelled tasks. Failed tasks stay until somebody solves them. */
        val RETENTION: Duration = Duration.ofDays(90)
    }
}
