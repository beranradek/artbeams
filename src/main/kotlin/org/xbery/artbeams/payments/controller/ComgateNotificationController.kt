package org.xbery.artbeams.payments.controller

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import org.xbery.artbeams.payments.comgate.ComgateIpAllowList
import org.xbery.artbeams.payments.domain.PaymentProvider
import org.xbery.artbeams.payments.gateway.IncomingNotification
import org.xbery.artbeams.payments.gateway.PaymentGatewayAuthenticationException
import org.xbery.artbeams.payments.gateway.PaymentNotificationFormatException
import org.xbery.artbeams.payments.service.PaymentVerificationService
import org.xbery.artbeams.systemevents.domain.SystemEventType
import org.xbery.artbeams.systemevents.service.SystemEventLogService
import java.net.URLEncoder
import jakarta.servlet.http.HttpServletRequest

/**
 * Receives Comgate push notifications (payment result in the background, "Result URL" in the Comgate Client Portal).
 * The notification only triggers a server-side status verification; it never sets a status by itself.
 * Responses: 2xx = processed (Comgate stops repeating), other = Comgate repeats the notification (up to 1,000 times).
 *
 * Docs: https://apidoc.comgate.cz/en/push-notifikace
 *
 * @author Radek Beran
 */
@RestController
class ComgateNotificationController(
    private val ipAllowList: ComgateIpAllowList,
    private val verificationService: PaymentVerificationService,
    private val systemEventLogService: SystemEventLogService
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @PostMapping(NOTIFICATION_PATH)
    fun receiveNotification(
        request: HttpServletRequest,
        @RequestBody(required = false) body: ByteArray?
    ): ResponseEntity<Void> {
        val remoteAddress = request.remoteAddr
        when (ipAllowList.check(remoteAddress)) {
            ComgateIpAllowList.Decision.ALLOWED -> {
                Unit
            }

            ComgateIpAllowList.Decision.DENIED -> {
                logger.warn("Comgate notification from not allowed address $remoteAddress rejected")
                systemEventLogService.logWarn(
                    ctx = null,
                    eventType = SystemEventType.PAYMENT_NOTIFICATION_REJECTED,
                    message = "Comgate notification from not allowed address $remoteAddress " +
                        "(X-Forwarded-For: ${request.getHeader("X-Forwarded-For")})"
                )
                return ResponseEntity.status(HttpStatus.FORBIDDEN).build()
            }

            ComgateIpAllowList.Decision.LIST_UNAVAILABLE -> {
                logger.error("Comgate notification cannot be checked, IP list is not available; Comgate will repeat it")
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build()
            }
        }

        val notification = IncomingNotification(request.contentType, readBody(request, body), remoteAddress)
        return try {
            verificationService.handleNotification(PaymentProvider.COMGATE, notification)
            ResponseEntity.ok().build()
        } catch (e: PaymentGatewayAuthenticationException) {
            ResponseEntity.status(HttpStatus.FORBIDDEN).build()
        } catch (e: PaymentNotificationFormatException) {
            logger.warn("Invalid Comgate notification: ${e.message}")
            ResponseEntity.badRequest().build()
        } catch (e: Exception) {
            // Reason: a temporary failure (status API timeout, DB error) - Comgate repeats the notification later.
            logger.error("Processing of Comgate notification failed, Comgate will repeat it: ${e.javaClass.simpleName} ${e.message}")
            ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build()
        }
    }

    /**
     * Returns the raw body. Reason: when a filter already read form parameters, the body stream is empty and the
     * form is rebuilt from the parsed parameters.
     */
    private fun readBody(request: HttpServletRequest, body: ByteArray?): ByteArray {
        if (body != null && body.isNotEmpty()) return body
        val isForm = request.contentType?.lowercase()?.startsWith("application/x-www-form-urlencoded") == true
        if (!isForm) return body ?: ByteArray(0)
        return request.parameterMap.entries
            .joinToString("&") { (key, values) ->
                URLEncoder.encode(key, Charsets.UTF_8) + "=" + URLEncoder.encode(values.firstOrNull().orEmpty(), Charsets.UTF_8)
            }.toByteArray(Charsets.UTF_8)
    }

    companion object {
        const val NOTIFICATION_PATH = "/api/payments/comgate/notification"
    }
}
