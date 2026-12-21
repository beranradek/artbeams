package org.xbery.artbeams.payments.comgate.api

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/**
 * Response containing only the result code and message: used by "refund" and "cancel" methods.
 *
 * Docs: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-refund (Responses, 200),
 * https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-cancel (Responses, 200).
 *
 * @author Radek Beran
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class ComgateResultResponse(
    /** Return code, 0 = OK, see [ComgateResultCode]. */
    val code: Int? = null,
    val message: String? = null
)
