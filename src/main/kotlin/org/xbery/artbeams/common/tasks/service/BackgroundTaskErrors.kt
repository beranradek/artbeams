package org.xbery.artbeams.common.tasks.service

import feign.FeignException
import org.springframework.web.client.HttpStatusCodeException
import org.xbery.artbeams.common.security.PersonalDataMasker

/** Description of a failure for administration and logs, without personal data and tokens. */
object BackgroundTaskErrors {
    /** More than what is stored, it only limits the time of masking. */
    private const val MESSAGE_MAX_LENGTH = 2000
    private const val STACK_TRACE_MAX_CHARS = 10_000
    private const val CAUSES_MAX = 20

    fun describe(error: Throwable): String = when (error) {
        // Reason: messages of HTTP clients contain the response body, where the service may repeat the customer's data.
        // Only the Mailgun client uses Feign.
        is FeignException -> if (error.status() > 0) "Mailgun returned HTTP ${error.status()}" else "Mailgun did not respond (${causeName(error)})"

        is HttpStatusCodeException -> "External service returned HTTP ${error.statusCode.value()}"

        else -> "${error::class.simpleName}: ${PersonalDataMasker.mask(error.message.orEmpty().take(MESSAGE_MAX_LENGTH))}"
    }

    /** Stack trace for finding the cause of an unexpected failure, masked in the same way. */
    fun stackTrace(error: Throwable, maxChars: Int = STACK_TRACE_MAX_CHARS): String {
        val text = generateSequence(error) { it.cause }
            .take(CAUSES_MAX)
            .filter { it is FeignException || it is HttpStatusCodeException }
            // Reason: exceptions that wrap the error of a HTTP client often repeat its message.
            .fold(error.stackTraceToString()) { text, httpError ->
                httpError.message?.takeIf { it.isNotEmpty() }?.let { text.replace(it, describe(httpError)) } ?: text
            }
        // Reason: the first take limits the time of masking. It is longer than the result, so a cut e-mail address does not get in.
        return PersonalDataMasker.mask(text.take(2 * maxChars)).take(maxChars)
    }

    private fun causeName(error: Throwable): String = (error.cause ?: error)::class.simpleName.orEmpty()
}
