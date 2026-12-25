package org.xbery.artbeams.postpayment.domain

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
    ADMIN_ALERT("Alert e-mail for administrator")
}

enum class PostPaymentTaskStatus {
    /** Waits for the first or next attempt. */
    PENDING,

    DONE,

    /** All attempts failed (or the failure is permanent). Only the administrator can start it again. */
    FAILED,

    /** Not needed any more, e.g. the order was refunded. */
    CANCELLED
}

data class PostPaymentTask(
    val id: String,
    val orderId: String,
    val type: PostPaymentTaskType,
    /** Order item ID or order ID, see [PostPaymentTaskType]. */
    val subjectId: String,
    val status: PostPaymentTaskStatus,
    /** Number of started attempts, including the current one. */
    val attempts: Int,
    val nextAttemptAt: Instant? = null,
    /** End of the lease of the application instance that works on the task now. */
    val claimedUntil: Instant? = null,
    val finishedAt: Instant? = null,
    /** Reason of the last failure, without personal data. */
    val lastError: String? = null
)
