package org.xbery.artbeams.payments.comgate.api

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/**
 * Response of Comgate "status" method, `GET /v2.0/payment/transId/{transId}.json`.
 * Payment fields are present only when [code] is 0. Numbers and booleans are transferred as strings.
 * Personal fields (email, payerName, payerAcc) must never be logged.
 *
 * Docs: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-status (Responses, 200),
 * statuses: https://apidoc.comgate.cz/en/stavy-plateb
 *
 * @author Radek Beran
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class ComgatePaymentStatusResponse(
    /** Return code: 0 OK, 1100 unknown error, 1200 database error, 1400 bad request, 1500 unexpected error. */
    val code: Int? = null,
    val message: String? = null,
    /** "true" = test payment, "false" = production payment. */
    val test: String? = null,
    /** Price of the product in cents or pennies. */
    val price: String? = null,
    /** Currency code according to ISO 4217. */
    val curr: String? = null,
    /** Short product description (1-16 characters). */
    val label: String? = null,
    /** Payment reference in the e-shop system (our order number). */
    val refId: String? = null,
    /** Payment method used, from the table of payment methods. */
    val method: String? = null,
    /** Payer's contact e-mail (personal data). */
    val email: String? = null,
    /** Unique alphanumeric transaction identifier. */
    val transId: String? = null,
    /** Current transaction status: PENDING, PAID, CANCELLED, AUTHORIZED. */
    val status: String? = null,
    /** Reason for payment rejection of the last attempt, e.g. CUSTOMER_CLICK, NO_FUNDS, REJECTED_BY_BANK. */
    val paymentErrorReason: String? = null,
    /** Transaction fee in cents or pennies, or "unknown". */
    val fee: String? = null
)
