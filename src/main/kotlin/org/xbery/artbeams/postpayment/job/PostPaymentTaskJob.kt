package org.xbery.artbeams.postpayment.job

import org.springframework.scheduling.annotation.Async
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.xbery.artbeams.postpayment.service.PostPaymentTaskProcessor

@Component
class PostPaymentTaskJob(
    private val processor: PostPaymentTaskProcessor
) {
    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT30S")
    fun processDue() = processor.processDue()

    /** Processes new tasks at once in the background, so the customer does not wait for the next scheduled run. */
    @Async
    fun processNow() {
        processor.processDue()
    }
}
