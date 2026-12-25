package org.xbery.artbeams.systemevents.service

import feign.FeignException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.web.client.HttpStatusCodeException
import org.xbery.artbeams.common.context.OperationCtx
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.overview.ResultPage
import org.xbery.artbeams.common.security.PersonalDataMasker
import org.xbery.artbeams.common.tasks.service.BackgroundTaskErrors
import org.xbery.artbeams.systemevents.domain.SystemEventLogEntry
import org.xbery.artbeams.systemevents.domain.SystemEventSeverity
import org.xbery.artbeams.systemevents.domain.SystemEventType
import org.xbery.artbeams.systemevents.repository.SystemEventLogRepository
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.util.Locale
import java.util.UUID
import jakarta.servlet.http.HttpServletRequest

/**
 * @author Radek Beran
 */
@Service
class SystemEventLogServiceImpl(
    private val repository: SystemEventLogRepository
) : SystemEventLogService {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override fun logError(
        ctx: OperationCtx?,
        eventType: SystemEventType,
        message: String,
        throwable: Throwable,
        request: HttpServletRequest?,
        entityType: String?,
        entityId: String?,
        userId: String?,
        details: String?
    ) {
        log(
            ctx = ctx,
            severity = SystemEventSeverity.ERROR,
            eventType = eventType,
            message = message,
            throwable = throwable,
            request = request,
            entityType = entityType,
            entityId = entityId,
            userId = userId,
            details = details
        )
    }

    override fun logWarn(
        ctx: OperationCtx?,
        eventType: SystemEventType,
        message: String,
        request: HttpServletRequest?,
        entityType: String?,
        entityId: String?,
        userId: String?,
        details: String?
    ) {
        log(
            ctx = ctx,
            severity = SystemEventSeverity.WARN,
            eventType = eventType,
            message = message,
            throwable = null,
            request = request,
            entityType = entityType,
            entityId = entityId,
            userId = userId,
            details = details
        )
    }

    override fun findEvents(
        pagination: Pagination,
        severity: SystemEventSeverity?,
        eventType: SystemEventType?,
        startTime: Instant?,
        endTime: Instant?
    ): ResultPage<SystemEventLogEntry> =
        repository.findEvents(pagination, severity, eventType, startTime, endTime)

    private fun log(
        ctx: OperationCtx?,
        severity: SystemEventSeverity,
        eventType: SystemEventType,
        message: String,
        throwable: Throwable?,
        request: HttpServletRequest?,
        entityType: String?,
        entityId: String?,
        userId: String?,
        details: String?
    ) {
        try {
            val sanitizedMessage = sanitizeText(message, MESSAGE_MAX_CHARS)
            val sanitizedDetails = details?.let { sanitizeText(it, DETAILS_MAX_CHARS) }
            val stack = throwable?.let { sanitizeText(stackTraceToString(it), STACK_TRACE_MAX_CHARS) }
            val stamp = ctx?.stamp
            val entry =
                SystemEventLogEntry(
                    id = UUID.randomUUID().toString(),
                    eventTime = stamp?.time ?: Instant.now(),
                    severity = severity,
                    eventType = eventType,
                    origin = stamp?.origin,
                    message = sanitizedMessage,
                    details = sanitizedDetails,
                    stackTrace = stack,
                    entityType = entityType,
                    entityId = entityId?.let { if (it.contains("@")) PersonalDataMasker.maskEmail(it) else it },
                    userId = userId ?: ctx?.loggedUser?.id,
                    ipAddress = request?.remoteAddr?.let { maskIp(it) },
                    userAgent = request?.getHeader("User-Agent")?.take(USER_AGENT_MAX_CHARS),
                    correlationId = null
                )
            repository.create(entry)
        } catch (e: Exception) {
            logger.error("Failed to write system event log entry (type={}, severity={}): {}", eventType, severity, e.message, e)
        }
    }

    // Reason: the first take limits the time of masking. It is longer than the result, so a cut e-mail address does not get in.
    private fun sanitizeText(text: String, maxChars: Int): String = PersonalDataMasker.mask(text.take(2 * maxChars)).take(maxChars)

    private fun maskIp(ip: String): String {
        // Best-effort: keep coarse network info for debugging without storing full IP.
        return if (ip.contains(":")) {
            // IPv6: keep first 4 hextets
            val parts = ip.lowercase(Locale.ROOT).split(":")
            parts.take(4).joinToString(":") + "::/64"
        } else {
            // IPv4: keep /24
            val parts = ip.split(".")
            if (parts.size == 4) parts.take(3).joinToString(".") + ".0/24" else "*/24"
        }
    }

    private fun stackTraceToString(t: Throwable): String {
        val sw = StringWriter()
        t.printStackTrace(PrintWriter(sw))
        // Reason: messages of HTTP clients contain the response body, where the service may repeat data of the customer.
        return generateSequence(t) { it.cause }
            .take(CAUSES_MAX)
            .filter { it is FeignException || it is HttpStatusCodeException }
            .fold(sw.toString()) { text, error ->
                error.message?.takeIf { it.isNotEmpty() }?.let { text.replace(it, BackgroundTaskErrors.describe(error)) } ?: text
            }
    }

    private companion object {
        const val CAUSES_MAX: Int = 20
        const val MESSAGE_MAX_CHARS: Int = 2000
        const val DETAILS_MAX_CHARS: Int = 10_000
        const val STACK_TRACE_MAX_CHARS: Int = 20_000
        const val USER_AGENT_MAX_CHARS: Int = 200
    }
}
