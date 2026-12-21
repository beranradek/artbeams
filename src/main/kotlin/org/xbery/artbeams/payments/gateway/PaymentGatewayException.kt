package org.xbery.artbeams.payments.gateway

import org.xbery.artbeams.payments.domain.PaymentProvider

/**
 * Error of a call to a payment gateway. Messages never contain credentials.
 *
 * @param provider payment provider which failed
 * @param code provider specific error code (if known)
 * @param retryable true if the same call can succeed when repeated later (temporary error)
 *
 * @author Radek Beran
 */
open class PaymentGatewayException(
    val provider: PaymentProvider,
    val code: String?,
    message: String,
    val retryable: Boolean,
    cause: Throwable? = null
) : RuntimeException(message, cause)

/**
 * Notification could not be authenticated (wrong merchant identifier or secret).
 */
class PaymentGatewayAuthenticationException(
    provider: PaymentProvider,
    message: String
) : PaymentGatewayException(provider, null, message, retryable = false)

/**
 * Call to the payment gateway timed out or the connection failed. Result of the operation is not known.
 */
class PaymentGatewayTimeoutException(
    provider: PaymentProvider,
    message: String,
    cause: Throwable? = null
) : PaymentGatewayException(provider, null, message, retryable = true, cause = cause)

/**
 * Notification has an invalid format (cannot be parsed or misses required fields).
 */
class PaymentNotificationFormatException(
    provider: PaymentProvider,
    message: String
) : PaymentGatewayException(provider, null, message, retryable = false)
