package org.xbery.artbeams.postpayment.job

import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.xbery.artbeams.postpayment.repository.OldPostPaymentTaskRepository
import java.time.Clock

/**
 * Moves tasks of the previous application version to the shared queue. It repeats, because the previous version still adds tasks and
 * finishes the claimed ones when the new version starts. To be removed together with the table post_payment_tasks.
 */
@Component
class OldPostPaymentTaskJob(
    private val repository: OldPostPaymentTaskRepository,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT1S")
    fun moveTasks() {
        val moved = repository.moveToBackgroundTasks(clock.instant())
        if (moved > 0) {
            logger.info("Moved {} tasks from post_payment_tasks to background_tasks", moved)
        }
    }
}
