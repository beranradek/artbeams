package org.xbery.artbeams.payments.comgate.api

import com.fasterxml.jackson.annotation.JsonInclude

/**
 * Request body of Comgate "refund" method, `POST /v2.0/refund.json`.
 * The refunded payment must be in PAID status; test payments can only be refunded by a test refund.
 *
 * Docs: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-refund (Request Body schema).
 *
 * @author Radek Beran
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class ComgateRefundRequest(
    /** Unique alphanumeric transaction identifier of the refunded payment. */
    val transId: String,
    /** Refund amount in cents or pennies (int32), full or partial amount of the transaction. */
    val amount: Int,
    /** true = test refund (original payment is not refunded). */
    val test: Boolean,
    /** Refund identification on the client's side (need not be unique). */
    val refId: String? = null
)
