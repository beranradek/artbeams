package org.xbery.artbeams.emailtemplates.service

import org.springframework.stereotype.Service
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.emailtemplates.domain.EmailTemplate
import org.xbery.artbeams.emailtemplates.repository.EmailTemplateRepository

/**
 * Editing of e-mail templates.
 * @author Radek Beran
 */
@Service
class EmailTemplateService(
    private val repository: EmailTemplateRepository
) {
    fun findAll(): List<EmailTemplate> = repository.findAll()

    fun requireById(id: String): EmailTemplate = requireNotNull(repository.findById(id)) { "Email template not found" }

    fun create(templateKey: String, subject: String, bodyHtml: String, actorId: String): EmailTemplate {
        val normalizedKey = templateKey.trim()
        require(normalizedKey.matches(KEY_FORMAT)) { "Template key may contain only lowercase letters, digits and hyphens" }
        require(repository.findByKey(normalizedKey) == null) { "Template key already exists" }
        requireValidContent(subject, bodyHtml)
        return repository.save(EmailTemplate(AssetAttributes.EMPTY.updatedWith(actorId), normalizedKey, subject.trim(), bodyHtml, false))
    }

    fun update(id: String, subject: String, bodyHtml: String, actorId: String): EmailTemplate {
        val existing = requireById(id)
        requireValidContent(subject, bodyHtml)
        return repository.update(existing.copy(common = existing.common.updatedWith(actorId), subject = subject.trim(), bodyHtml = bodyHtml))
    }

    private fun requireValidContent(subject: String, bodyHtml: String) {
        require(subject.isNotBlank() && subject.length <= MAX_SUBJECT_LENGTH && bodyHtml.isNotBlank()) { "Subject and body are required" }
        // Reason: a line break in a subject could add another header to the e-mail.
        require(subject.trim().none(Char::isISOControl)) { "The subject must be one line without control characters" }
    }

    companion object {
        const val MAX_SUBJECT_LENGTH = 500
        private val KEY_FORMAT = Regex("[a-z0-9-]{1,80}")
    }
}
