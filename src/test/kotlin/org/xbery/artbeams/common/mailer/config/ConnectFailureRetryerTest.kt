package org.xbery.artbeams.common.mailer.config

import feign.Request
import feign.RetryableException
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException

class ConnectFailureRetryerTest :
    StringSpec({
        fun failure(cause: IOException) = RetryableException(
            -1,
            cause.message,
            Request.HttpMethod.POST,
            cause,
            null,
            Request.create(Request.HttpMethod.POST, "http://localhost", emptyMap(), null, Charsets.UTF_8, null)
        )

        "repeats a request that did not reach the server, with a limit" {
            val retryer = ConnectFailureRetryer().clone()

            shouldNotThrowAny { repeat(4) { retryer.continueOrPropagate(failure(ConnectException("refused"))) } }
            shouldThrow<RetryableException> { retryer.continueOrPropagate(failure(ConnectException("refused"))) }
        }

        "does not repeat a request that the server may have accepted" {
            shouldThrow<RetryableException> { ConnectFailureRetryer().continueOrPropagate(failure(SocketTimeoutException("Read timed out"))) }
        }
    })
