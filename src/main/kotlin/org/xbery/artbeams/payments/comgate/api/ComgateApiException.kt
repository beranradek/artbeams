package org.xbery.artbeams.payments.comgate.api

import org.xbery.artbeams.payments.domain.PaymentProvider
import org.xbery.artbeams.payments.gateway.PaymentGatewayException

/**
 * Comgate API returned an error: non-zero "code" in the response body or an HTTP error status.
 * Codes: [ComgateResultCode], docs https://apidoc.comgate.cz/en/api/rest/ (response "code" of each method).
 *
 * @param resultCode Comgate return code (null for HTTP level errors)
 * @param httpStatus HTTP status of the response
 *
 * @author Radek Beran
 */
class ComgateApiException(
    val resultCode: Int?,
    val httpStatus: Int,
    message: String,
    retryable: Boolean
) : PaymentGatewayException(
        provider = PaymentProvider.COMGATE,
        code = resultCode?.toString() ?: "HTTP_$httpStatus",
        message = message,
        retryable = retryable
    ) {
    /** Documented result code, if known. */
    val documentedCode: ComgateResultCode? get() = resultCode?.let { ComgateResultCode.fromCode(it) }
}
