package org.xbery.artbeams.postpayment.domain

import org.xbery.artbeams.common.tasks.domain.BackgroundTask
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskKind
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskOwner
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskStatus
import java.time.Instant

/** Step that follows a confirmed payment of an order. Each step is stored once per order or order item. */
enum class PostPaymentTaskType(
    /** Name shown in administration. */
    val label: String
) {
    /** Password setup e-mail or member section access e-mail for the customer. Its subject is the order. */
    ACCESS_EMAIL("Access e-mail"),

    /** Start of the product e-mail workflows (acquisition trigger). Its subject is the order item. */
    EMAIL_WORKFLOW("Start of product e-mail series"),

    /** Subscription of the customer to the mailing group of the product (MailerLite). Its subject is the order item. */
    MAILING_GROUP("Subscription to mailing group"),

    /** Alert for the administrator that a step of the order failed. Its subject is the order. */
    ADMIN_ALERT("Alert e-mail for administrator");

    /** Kind of the background task that performs the step. */
    val kind = BackgroundTaskKind("POST_PAYMENT_$name", BackgroundTaskKind.PRIORITY_PAYMENT)

    companion object {
        fun ofKind(kindName: String): PostPaymentTaskType? = entries.find { it.kind.name == kindName }
    }
}

/** Background task of an order, as administration shows it. */
data class PostPaymentTask(
    val orderId: String,
    val type: PostPaymentTaskType,
    /** Order item ID or order ID, see [PostPaymentTaskType]. */
    val subjectId: String,
    val status: BackgroundTaskStatus,
    /** Number of started attempts, including the current one. */
    val attempts: Int,
    val nextAttemptAt: Instant? = null,
    val finishedAt: Instant? = null,
    /** Reason of the last failure, without personal data. */
    val lastError: String? = null
) {
    companion object {
        const val OWNER_TYPE = "ORDER"

        fun ownerOf(orderId: String) = BackgroundTaskOwner(OWNER_TYPE, orderId)

        /** Returns null for a task of another feature. */
        fun of(task: BackgroundTask): PostPaymentTask? = PostPaymentTaskType.ofKind(task.kind)?.let { type ->
            PostPaymentTask(
                orderId = requireNotNull(task.owner).id,
                type = type,
                subjectId = task.key,
                status = task.status,
                attempts = task.attempts,
                nextAttemptAt = task.nextAttemptAt,
                finishedAt = task.finishedAt,
                lastError = task.lastError
            )
        }
    }
}
