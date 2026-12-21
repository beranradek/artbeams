package org.xbery.artbeams.payments.domain

/**
 * Status of one payment attempt in our system (provider independent).
 * Provider states are mapped to these values explicitly by each gateway implementation.
 *
 * Allowed transitions:
 * ```
 * CREATED -> PENDING | FAILED
 * PENDING -> AUTHORIZED | PAID | CANCELLED
 * AUTHORIZED -> PAID | CANCELLED
 * PAID -> REFUNDED
 * ```
 *
 * @author Radek Beran
 */
enum class PaymentStatus {
    /** Local record exists, the provider call to create the payment has not finished yet. */
    CREATED,

    /** Provider created the payment; the result is not known yet. */
    PENDING,

    /** Funds are reserved (pre-authorization); not final. */
    AUTHORIZED,

    /** Payment was paid; verified on the provider side. */
    PAID,

    /** Payment was not completed (cancelled by payer or merchant, expired, rejected). Final. */
    CANCELLED,

    /** Full refund was accepted by the provider. Final. */
    REFUNDED,

    /** Provider call to create the payment failed, the payer was never redirected. Final. */
    FAILED;

    /** True if the status cannot change any more. */
    val isFinal: Boolean
        get() = this == CANCELLED || this == REFUNDED || this == FAILED

    /** True if this status can be followed by [next]. */
    fun canTransitionTo(next: PaymentStatus): Boolean = next in (TRANSITIONS[this] ?: emptySet())

    /** Statuses from which a payment can move to this status. */
    fun allowedPredecessors(): Set<PaymentStatus> = entries.filter { it.canTransitionTo(this) }.toSet()

    companion object {
        private val TRANSITIONS: Map<PaymentStatus, Set<PaymentStatus>> = mapOf(
            CREATED to setOf(PENDING, FAILED),
            PENDING to setOf(AUTHORIZED, PAID, CANCELLED),
            AUTHORIZED to setOf(PAID, CANCELLED),
            PAID to setOf(REFUNDED)
        )
    }
}
