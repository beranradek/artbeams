package org.xbery.artbeams.common.mailer.config

import feign.RetryableException
import feign.Retryer
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException

/**
 * Repeats a request only when the connection was not established.
 * Reason: after a read timeout the provider may already have accepted the e-mail, so the default retryer could send it several times.
 */
class ConnectFailureRetryer : Retryer.Default() {
    override fun continueOrPropagate(e: RetryableException) {
        val cause = e.cause
        if (cause !is ConnectException && cause !is UnknownHostException && cause !is NoRouteToHostException) throw e
        super.continueOrPropagate(e)
    }

    override fun clone(): Retryer = ConnectFailureRetryer()
}
