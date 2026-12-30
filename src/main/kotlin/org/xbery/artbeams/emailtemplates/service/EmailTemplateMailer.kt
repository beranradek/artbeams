package org.xbery.artbeams.emailtemplates.service

import org.springframework.stereotype.Service
import org.xbery.artbeams.common.mailer.service.MailgunMailSender
import org.xbery.artbeams.emailtemplates.domain.EmailTemplate
import org.xbery.artbeams.emailtemplates.repository.EmailTemplateRepository

/** Subject and HTML body of an e-mail template with substituted variables. */
data class RenderedEmail(
    val subject: String,
    val bodyHtml: String
)

@Service
class EmailTemplateMailer(
    private val repository: EmailTemplateRepository,
    private val mailSender: MailgunMailSender,
    private val commonVariables: CommonEmailVariables
) {
    fun send(templateKey: String, recipient: String, variables: Map<String, String>) {
        send(recipient, render(requireTemplate(templateKey), variables))
    }

    /** Sends an already rendered e-mail with optional additional MIME headers (e.g. List-Unsubscribe). */
    fun send(recipient: String, email: RenderedEmail, headers: Map<String, String> = emptyMap()) {
        mailSender.sendMailWithHtml(recipient, email.subject, email.bodyHtml, headers = headers)
    }

    fun requireTemplate(templateKey: String): EmailTemplate =
        requireNotNull(repository.findByKey(templateKey)) { "E-mail template '$templateKey' not found" }

    /** Renders the template with given and common variables; [bodyHtmlSource] replaces the stored body source (e.g. with an appended footer). */
    fun render(template: EmailTemplate, variables: Map<String, String>, bodyHtmlSource: String = template.bodyHtml): RenderedEmail {
        val allVariables = commonVariables.values() + variables
        return RenderedEmail(
            EmailTemplateRenderer.renderSubject(template.subject, allVariables),
            EmailTemplateRenderer.renderHtml(bodyHtmlSource, allVariables)
        )
    }
}
