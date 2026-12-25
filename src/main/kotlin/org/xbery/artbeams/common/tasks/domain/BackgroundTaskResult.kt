package org.xbery.artbeams.common.tasks.domain

import java.time.Instant

/** Result of an attempt that did not fail. A failed attempt throws an exception. */
sealed interface BackgroundTaskResult {
    data object Done : BackgroundTaskResult

    /** It is not the right time for the task now. It does not count as an attempt. */
    data class NotNow(
        val nextAttemptAt: Instant
    ) : BackgroundTaskResult

    /** The task is not needed any more. The reason must not contain personal data. */
    data class Cancelled(
        val reason: String
    ) : BackgroundTaskResult
}

/** Failure that another attempt cannot fix. The message must not contain personal data. */
class PermanentTaskFailureException(
    message: String
) : RuntimeException(message)
