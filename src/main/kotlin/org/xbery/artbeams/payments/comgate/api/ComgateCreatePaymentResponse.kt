package org.xbery.artbeams.payments.comgate.api

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/**
 * Response of Comgate "create" method (HTTP 201 "Creates a new payment").
 *
 * Docs: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-create (Responses, 201).
 *
 * @author Radek Beran
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class ComgateCreatePaymentResponse(
    /** Return code, 0 = OK, see [ComgateResultCode]. */
    val code: Int? = null,
    val message: String? = null,
    /** Unique alphanumeric identifier (code) of the transaction, e.g. "AB12-CD34-EF56". */
    val transId: String? = null,
    /** URL of the page where the Payer is to be redirected; must be used without modification. */
    val redirect: String? = null
)
