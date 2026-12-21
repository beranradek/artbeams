package org.xbery.artbeams.banktransfer.domain

/**
 * Result of preparing bank transfer instructions for an order.
 *
 * @author Radek Beran
 */
sealed class BankTransferInstructionsResult {
    /** Instructions are available, the order can be paid by bank transfer. */
    data class Available(
        val instructions: BankTransferInstructions
    ) : BankTransferInstructionsResult()

    /**
     * Instructions are not available (order is paid, cancelled or payment data is missing/invalid).
     * @param userMessage message for the customer
     */
    data class Unavailable(
        val userMessage: String
    ) : BankTransferInstructionsResult()
}
