package org.xbery.artbeams.indexnow.service

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.restclient.RestTemplateBuilder
import org.springframework.context.annotation.Bean
import org.springframework.stereotype.Component
import org.springframework.web.client.RestTemplate
import java.time.Duration

/**
 * Configuration of IndexNow (https://www.indexnow.org). Without a valid key the whole feature is switched off.
 * @author Radek Beran
 */
@Component
class IndexNowConfig(
    @Value("\${indexnow.key:}") configuredKey: String,
    @Value("\${indexnow.endpoints:}") configuredEndpoints: String
) {
    /** Key that proves ownership of the website, or null when the feature is switched off. */
    val key: String? = configuredKey.trim().takeIf { KEY_FORMAT.matches(it) }

    val endpoints: List<String> = configuredEndpoints.split(",").map { it.trim() }.filter { it.isNotEmpty() }

    init {
        if (key == null && configuredKey.isNotBlank()) {
            LoggerFactory
                .getLogger(IndexNowConfig::class.java)
                .warn("IndexNow is switched off: indexnow.key must have 8 to 128 characters a-z, A-Z, 0-9 or dash")
        }
    }

    @Bean
    @Qualifier(FEATURE_NAME)
    fun indexNowRestTemplate(builder: RestTemplateBuilder): RestTemplate = builder
        .connectTimeout(Duration.ofSeconds(5))
        .readTimeout(Duration.ofSeconds(10))
        .build()

    companion object {
        const val FEATURE_NAME = "indexnow.api"
        private val KEY_FORMAT = Regex("[A-Za-z0-9-]{8,128}")
    }
}
