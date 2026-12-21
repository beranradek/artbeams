package org.xbery.artbeams.payments.domain

/**
 * Result of a server-side verification of a payment with the provider.
 *
 * @author Radek Beran
 */
enum class VerificationOutcome {
    /** Verified state was applied (or was already applied before). */
    APPLIED,

    /** Data from the provider does not match our payment (amount, currency, order number, test mode); nothing changed. */
    MISMATCH,

    /** Order cannot be paid any more (e.g. refunded); payment is recorded, order unchanged. */
    ORDER_NOT_PAYABLE,

    /** Order was already paid by another payment; this payment is a duplicate to refund manually. */
    DUPLICATE
}

/**
 * Payment after verification and the verification outcome.
 */
data class VerificationResult(
    val payment: Payment,
    val outcome: VerificationOutcome
)
