package org.xbery.artbeams.common.tasks.service

import org.xbery.artbeams.common.tasks.domain.BackgroundTask
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskKind
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskLink
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskResult
import org.xbery.artbeams.common.tasks.domain.RetryPolicy
import java.time.Instant

/**
 * Performs background tasks of some kinds. A new feature implements this interface as a Spring bean and adds tasks by
 * [BackgroundTaskService], everything else (claiming, retries, giving up, cleanup) is shared.
 */
interface BackgroundTaskHandler {
    val kinds: Set<BackgroundTaskKind>

    val retryPolicy: RetryPolicy get() = RetryPolicy.ONE_DAY

    /**
     * Performs one attempt. An exception means failure: the task is repeated by [retryPolicy], or given up at once after
     * [org.xbery.artbeams.common.tasks.domain.PermanentTaskFailureException].
     *
     * The task can be repeated also after a success that could not be saved (e.g. the application was killed), so check the current
     * state of the data first. It must end within [BackgroundTaskProcessor.LEASE_DURATION].
     */
    fun execute(task: BackgroundTask): BackgroundTaskResult

    /**
     * Called in the transaction that gives the task up, so e.g. an alert added here cannot be lost.
     * The task has the time of the last failure in finishedAt and its reason in lastError.
     */
    fun onGivenUp(task: BackgroundTask) {}

    /** Called after each failed attempt was saved, for logging. */
    fun onFailedAttempt(failure: BackgroundTaskFailure) {}

    /** Called in the transaction in which an administrator cancelled the task, e.g. to cancel also the data of the feature. */
    fun onCancelledByAdmin(task: BackgroundTask) {}

    /**
     * Links to the entities that the tasks are for (by the task ID), shown in the administration of background tasks.
     * Gets all tasks of the page at once, so load the data by one query. Labels must not contain personal data.
     */
    fun adminLinks(tasks: List<BackgroundTask>): Map<String, List<BackgroundTaskLink>> = emptyMap()
}

data class BackgroundTaskFailure(
    val task: BackgroundTask,
    val error: Exception,
    /** Description of the error without personal data. */
    val reason: String,
    /** Null when the task was given up. */
    val nextAttemptAt: Instant?
)
