package org.xbery.artbeams.common.mailer.service

import com.mailgun.api.v3.MailgunMessagesApi
import com.mailgun.model.message.Message
import feign.FeignException
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.xbery.artbeams.common.mailer.config.MailgunMailerConfig
import org.xbery.artbeams.common.security.PersonalDataMasker.maskEmail
import org.xbery.artbeams.common.tasks.service.BackgroundTaskErrors
import org.xbery.artbeams.systemevents.domain.SystemEventType
import org.xbery.artbeams.systemevents.service.SystemEventLogService

/**
 * Mailgun mailer for sending e-mails.
 * See also: https://github.com/mailgun/mailgun-java
 *
 * @author Radek Beran
 */
@Service
open class MailgunMailSender(
    private val mailerConfig: MailgunMailerConfig,
    private val mailgunMessagesApi: MailgunMessagesApi,
    private val systemEventLogService: SystemEventLogService
) {
    private val logger: Logger = LoggerFactory.getLogger(this::class.java)

    open fun sendMailWithText(recipientEmail: String, subject: String, body: String, replyTo: String? = null) {
        val subjectLine = toSingleLine(subject)
        logger.info("Sending email $subjectLine to ${maskEmail(recipientEmail)}")
        try {
            val message = Message
                .builder()
                .from(mailerConfig.getFrom())
                .replyTo(replyTo ?: mailerConfig.getReplyTo())
                .to(recipientEmail)
                .subject(subjectLine)
                .text(body)
                .build()
            mailgunMessagesApi.sendMessage(
                mailerConfig.getDomain(),
                message
            )
            logger.info("Email $subjectLine to ${maskEmail(recipientEmail)} was sent successfully.")
        } catch (ex: FeignException) {
            logMailerException(subjectLine, recipientEmail, ex)
            systemEventLogService.logError(
                ctx = null,
                eventType = SystemEventType.EMAIL_SEND_FAILED,
                message = "Mailgun text email failed: subject='$subjectLine', status=${ex.status()}",
                throwable = ex,
                entityType = "EMAIL",
                entityId = recipientEmail,
                details = "to=$recipientEmail"
            )
            throw ex
        } catch (ex: Exception) {
            logMailerException(subjectLine, recipientEmail, ex)
            systemEventLogService.logError(
                ctx = null,
                eventType = SystemEventType.EMAIL_SEND_FAILED,
                message = "Mailgun text email failed: subject='$subjectLine'",
                throwable = ex,
                entityType = "EMAIL",
                entityId = recipientEmail,
                details = "to=$recipientEmail"
            )
            throw ex
        }
    }

    open fun sendMailWithHtml(
        recipientEmail: String,
        subject: String,
        htmlBody: String,
        replyTo: String? = null,
        headers: Map<String, String> = emptyMap()
    ) {
        val subjectLine = toSingleLine(subject)
        logger.info("Sending HTML email $subjectLine to ${maskEmail(recipientEmail)}")
        try {
            val message = Message
                .builder()
                .from(mailerConfig.getFrom())
                .replyTo(replyTo ?: mailerConfig.getReplyTo())
                .to(recipientEmail)
                .subject(subjectLine)
                .html(htmlBody)
                // Reason: mailgun-java adds the "h:" prefix of custom MIME headers itself.
                .headers(headers)
                .build()
            mailgunMessagesApi.sendMessage(
                mailerConfig.getDomain(),
                message
            )
            logger.info("Email $subjectLine to ${maskEmail(recipientEmail)} was sent successfully.")
        } catch (ex: FeignException) {
            logMailerException(subjectLine, recipientEmail, ex)
            systemEventLogService.logError(
                ctx = null,
                eventType = SystemEventType.EMAIL_SEND_FAILED,
                message = "Mailgun HTML email failed: subject='$subjectLine', status=${ex.status()}",
                throwable = ex,
                entityType = "EMAIL",
                entityId = recipientEmail,
                details = "to=$recipientEmail"
            )
            throw ex
        } catch (ex: Exception) {
            logMailerException(subjectLine, recipientEmail, ex)
            systemEventLogService.logError(
                ctx = null,
                eventType = SystemEventType.EMAIL_SEND_FAILED,
                message = "Mailgun HTML email failed: subject='$subjectLine'",
                throwable = ex,
                entityType = "EMAIL",
                entityId = recipientEmail,
                details = "to=$recipientEmail"
            )
            throw ex
        }
    }

    // Reason: a subject can contain input of a visitor (for example a name). A line break must not get into a header or into the log.
    private fun toSingleLine(subject: String): String = subject.replace(CONTROL_CHARACTERS, " ")

    // Reason: the message and stack trace of the exception contain the response body, where Mailgun may repeat data of the customer.
    // The stack trace without it is in System Events.
    private fun logMailerException(subject: String, recipientEmail: String, ex: Exception) {
        logger.error(
            "Error while sending email $subject to ${maskEmail(recipientEmail)} by calling ${mailerConfig.getApiBaseUrl()}: " +
                BackgroundTaskErrors.describe(ex)
        )
    }

    companion object {
        private val CONTROL_CHARACTERS = Regex("(\\p{Cntrl}|\\R)+")
    }
}
