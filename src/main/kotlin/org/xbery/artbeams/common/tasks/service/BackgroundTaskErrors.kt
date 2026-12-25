package org.xbery.artbeams.common.tasks.service

import feign.FeignException
import org.springframework.web.client.HttpStatusCodeException
import org.xbery.artbeams.common.security.PersonalDataMasker

/** Short description of a failure for administration, without personal data and tokens. */
object BackgroundTaskErrors {
    /** More than what is stored, it only limits the time of masking. */
    private const val MESSAGE_MAX_LENGTH = 2000

    fun describe(error: Throwable): String = when (error) {
        // Reason: messages of HTTP clients contain the response body, where the service may repeat the customer's data.
        // Only the Mailgun client uses Feign.
        is FeignException -> if (error.status() > 0) "Mailgun returned HTTP ${error.status()}" else "Mailgun did not respond (${causeName(error)})"

        is HttpStatusCodeException -> "External service returned HTTP ${error.statusCode.value()}"

        else -> "${error::class.simpleName}: ${PersonalDataMasker.mask(error.message.orEmpty().take(MESSAGE_MAX_LENGTH))}"
    }

    private fun causeName(error: Throwable): String = (error.cause ?: error)::class.simpleName.orEmpty()
}
