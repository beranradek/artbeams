package org.xbery.artbeams.common.tasks.domain

import org.xbery.artbeams.common.overview.ResultPage

/** Link to an administration page. The label must not contain personal data. */
data class BackgroundTaskLink(
    val label: String,
    val url: String
)

/** Background task as administration shows it. */
data class BackgroundTaskOverviewItem(
    val task: BackgroundTask,
    /** Null for a task of another application version. */
    val maxAttempts: Int?,
    /** An application instance works on the task right now. */
    val inProgress: Boolean,
    val links: List<BackgroundTaskLink>
) {
    val canBeRestarted: Boolean = task.status == BackgroundTaskStatus.FAILED

    val canBeCancelled: Boolean = task.status == BackgroundTaskStatus.FAILED || (task.status == BackgroundTaskStatus.PENDING && !inProgress)
}

data class BackgroundTaskOverview(
    val resultPage: ResultPage<BackgroundTaskOverviewItem>,
    /** Kinds for the filter. */
    val kinds: List<String>
)
