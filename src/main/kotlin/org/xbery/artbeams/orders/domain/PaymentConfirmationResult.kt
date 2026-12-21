package org.xbery.artbeams.orders.domain

/**
 * Result of a payment confirmation of an order.
 *
 * @author Radek Beran
 */
enum class PaymentConfirmationResult {
    /** Order was marked as paid now; post-payment processing (e-mails, mailing groups) was done. */
    CONFIRMED,

    /**
     * Order was marked as paid now, but post-payment processing (e.g. access e-mail) failed. The failure is recorded
     * as a system event; the administrator must finish it manually (repeated confirmations do not retry it).
     */
    CONFIRMED_WITH_PROCESSING_ERROR,

    /** Order was already paid before (repeated confirmation); nothing was changed and no e-mails were sent. */
    ALREADY_PAID,

    /** Order is in a state that cannot be paid (e.g. refunded or returned); nothing was changed. */
    NOT_PAYABLE
}
