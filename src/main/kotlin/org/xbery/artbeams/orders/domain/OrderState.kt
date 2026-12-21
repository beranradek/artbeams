package org.xbery.artbeams.orders.domain

/**
 * @author Radek Beran
 */
enum class OrderState {
    /**
     * Order was created, not yet confirmed, maybe abandoned.
     */
    CREATED,

    /**
     * Order was confirmed by customer.
     */
    CONFIRMED,

    /**
     * Payment for order was received.
     */
    PAID,

    /**
     * Order is being processed - preparing for shipment.
     */
    PROCESSING,

    /**
     * Ordered items were shipped.
     */
    SHIPPED,

    /**
     * Ordered items were delivered to customer.
     */
    DELIVERED,

    /**
     * Order was cancelled by customer (from a state that allowed cancellation).
     */
    CANCELLED,

    /**
     * Order was returned by customer. Customer does not want to keep the ordered items.
     */
    RETURNED,

    /**
     * Order price was refunded back to customer.
     */
    REFUNDED;

    fun isAfterPayment(): Boolean = this == PAID || this == PROCESSING || this == SHIPPED || this == DELIVERED

    /**
     * True if a payment can be confirmed for an order in this state (the order is not paid yet and was not
     * returned or refunded). A payment can arrive also for a cancelled order (e.g. late bank transfer).
     */
    fun isPayable(): Boolean = this == CREATED || this == CONFIRMED || this == CANCELLED

    companion object {
        val PAYABLE_STATES = entries.filter { it.isPayable() }.map { it.name }

        val AFTER_PAYMENT_STATES = listOf(
            PAID.name,
            PROCESSING.name,
            SHIPPED.name,
            DELIVERED.name
        )
    }
}
