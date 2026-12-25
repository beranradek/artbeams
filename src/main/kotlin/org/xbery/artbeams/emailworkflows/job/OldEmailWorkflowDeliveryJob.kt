package org.xbery.artbeams.emailworkflows.job

import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.xbery.artbeams.emailworkflows.repository.OldEmailWorkflowDeliveryRepository
import java.time.Clock

/**
 * Moves planned deliveries of the previous application version to the shared queue. It repeats, because the previous version still plans
 * deliveries when the new version starts.
 */
@Component
class OldEmailWorkflowDeliveryJob(
    private val repository: OldEmailWorkflowDeliveryRepository,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT1S")
    fun moveDeliveries() {
        val moved = repository.moveToBackgroundTasks(clock.instant(), MAX_PER_RUN)
        if (moved > 0) {
            logger.info("Moved {} planned e-mail series deliveries to background_tasks", moved)
        }
        val cleaned = repository.removeRawErrors()
        if (cleaned > 0) {
            logger.info("Removed raw errors of {} e-mail series deliveries", cleaned)
        }
    }

    companion object {
        private const val MAX_PER_RUN = 500
    }
}
