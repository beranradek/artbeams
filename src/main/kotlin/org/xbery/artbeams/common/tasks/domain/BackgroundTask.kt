package org.xbery.artbeams.common.tasks.domain

import java.time.Instant

/** Kind of background tasks. Each kind is processed by one [org.xbery.artbeams.common.tasks.service.BackgroundTaskHandler]. */
data class BackgroundTaskKind(
    /** Unique name, stored with each task. Never rename it while tasks can exist. */
    val name: String,
    /** Due tasks with a higher priority are processed first. */
    val priority: Int
) {
    companion object {
        const val PRIORITY_DEFAULT = 0

        /** For steps that a paying customer waits for. */
        const val PRIORITY_PAYMENT = 100
    }
}

/** Entity that the task belongs to, e.g. an order. Its tasks can be listed, cancelled or deleted together. */
data class BackgroundTaskOwner(
    val type: String,
    val id: String
)

enum class BackgroundTaskStatus {
    /** Waits for the first or next attempt, or is being processed right now. */
    PENDING,

    DONE,

    /** All attempts failed or the failure is permanent. It stays until somebody starts it again. */
    FAILED,

    /** Not needed any more, e.g. the order was refunded. */
    CANCELLED
}

/** Task that says only when and how many times to try. The handler loads the data by [key], tasks contain no personal data. */
data class BackgroundTask(
    val id: String,
    /** Name of [BackgroundTaskKind]. */
    val kind: String,
    /** Unique within the kind, typically the ID of the processed entity. */
    val key: String,
    val owner: BackgroundTaskOwner?,
    val status: BackgroundTaskStatus,
    /** Number of started attempts, including the current one. */
    val attempts: Int,
    val created: Instant? = null,
    val nextAttemptAt: Instant? = null,
    /** End of the lease of the application instance that works on the task now. */
    val claimedUntil: Instant? = null,
    val finishedAt: Instant? = null,
    /** Reason of the last failure or cancellation, without personal data. */
    val lastError: String? = null
)
