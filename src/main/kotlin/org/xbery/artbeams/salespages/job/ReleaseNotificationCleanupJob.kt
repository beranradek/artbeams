package org.xbery.artbeams.salespages.job

import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.xbery.artbeams.salespages.service.ReleaseNotificationService

/**
 * Deletes e-mail addresses from requests for release notification whose links are not valid any more.
 * @author Radek Beran
 */
@Component
class ReleaseNotificationCleanupJob(
    private val releaseNotificationService: ReleaseNotificationService
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @Scheduled(cron = "0 45 3 * * *")
    fun cleanup() {
        val deleted = releaseNotificationService.deleteExpiredRequests()
        if (deleted > 0) logger.info("Deleted {} expired requests for release notification", deleted)
    }
}
