package org.xbery.artbeams.emailtemplates.service

import org.springframework.stereotype.Component
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.localisation.repository.LocalisationRepository

/**
 * Data of the sender and the website that each e-mail template can use. They are edited in the administration on one place.
 * @author Radek Beran
 */
@Component
class CommonEmailVariables(
    private val appConfig: AppConfig,
    private val localisationRepository: LocalisationRepository
) {
    fun values(): Map<String, String> {
        val webUrl = config("web.baseUrl").trimEnd('/')
        val privacyPage = localisationRepository.getEntries()["personal-data.protection.url"].orEmpty().trim()
        return mapOf(
            "senderName" to config("mailer.sender.name"),
            "senderAddress" to config("mailer.sender.address"),
            "webName" to config("web.name"),
            "webUrl" to webUrl,
            "privacyUrl" to if (privacyPage.startsWith("/")) webUrl + privacyPage else privacyPage.ifEmpty { webUrl }
        )
    }

    private fun config(key: String): String = appConfig.findConfig(key).orEmpty().trim()
}
