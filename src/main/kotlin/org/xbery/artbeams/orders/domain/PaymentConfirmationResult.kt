package org.xbery.artbeams.orders.domain

/**
 * Result of a payment confirmation of an order.
 *
 * @author Radek Beran
 */
enum class PaymentConfirmationResult {
    /** Order was marked as paid now; the steps that follow (e-mails, mailing groups) are done in the background. */
    CONFIRMED,

    /** Order was already paid before (repeated confirmation); nothing was changed and no e-mails were scheduled. */
    ALREADY_PAID,

    /** Order is in a state that cannot be paid (e.g. refunded or returned); nothing was changed. */
    NOT_PAYABLE
}
