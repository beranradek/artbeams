package org.xbery.artbeams.simpleshop.domain

/**
 * Document (invoice, order, payment request) from SimpleShop.cz API, only fields needed for payment verification.
 *
 * @author Radek Beran
 */
data class SimpleShopInvoice(
    /** SimpleShop document ID (webhook variable {id}). */
    val id: String,
    /** Document number (webhook variable {number}). */
    val number: String?,
    /** Variable symbol (webhook variable {VS}). */
    val variableSymbol: String?,
    /** Order number filled in the document (webhook variable {order_number}). */
    val orderNumber: String?,
    /** Bit flags of the document (webhook variable {flags}). */
    val flags: Int
) {
    val isPaid: Boolean get() = flags and FLAG_PAID != 0
    val isCancelled: Boolean get() = flags and FLAG_CANCELLED != 0

    /** True if the given order number is the number, variable symbol or order number of this document. */
    fun matchesOrderNumber(orderNumberToMatch: String): Boolean =
        listOfNotNull(number, variableSymbol, orderNumber).any { it == orderNumberToMatch }

    companion object {
        /** "Uhrazeno" - document is paid. */
        const val FLAG_PAID = 2

        /** "Doklad je stornován" - document is cancelled. */
        const val FLAG_CANCELLED = 8
    }
}
