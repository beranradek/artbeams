package org.xbery.artbeams.banktransfer.domain

import org.xbery.artbeams.prices.domain.Price

/**
 * Data for paying an order by bank transfer (shown as text and as QR Platba code).
 *
 * @author Radek Beran
 */
data class BankTransferInstructions(
    val account: CzechBankAccount,
    val amount: Price,
    val variableSymbol: String,
    val message: String,
    /** QR Platba (Short Payment Descriptor) payload. */
    val spdPayload: String
) {
    val accountNumber: String get() = account.displayValue
    val iban: String get() = account.toIban()
}
