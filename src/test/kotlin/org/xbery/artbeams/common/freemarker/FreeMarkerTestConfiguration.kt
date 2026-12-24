package org.xbery.artbeams.common.freemarker

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.web.servlet.view.freemarker.FreeMarkerConfigurer
import org.springframework.web.servlet.view.freemarker.FreeMarkerViewResolver

/**
 * Renders the real application templates with the production FreeMarker configuration.
 * @author Radek Beran
 */
@Configuration
@Import(FreemarkerConfig::class, FreeMarkerViewConfig::class)
open class FreeMarkerTestConfiguration {

    @Bean
    open fun freeMarkerConfigurer(): FreeMarkerConfigurer = FreeMarkerConfigurer().apply {
        setTemplateLoaderPath("classpath:/templates/")
        setDefaultEncoding("UTF-8")
    }

    @Bean
    open fun freeMarkerConfiguration(configurer: FreeMarkerConfigurer): freemarker.template.Configuration = configurer.configuration

    @Bean
    open fun freeMarkerViewResolver(): FreeMarkerViewResolver = FreeMarkerViewResolver("", ".ftl").apply {
        setContentType("text/html;charset=UTF-8")
        setRequestContextAttribute("requestContext")
    }

    companion object {
        private val LOCALISATION_INSERT = Regex("""INSERT INTO localisation .* VALUES \('([^']+)', '([^']*)'\);""")

        /** Localisations that are delivered with the application. */
        fun defaultLocalisations(): Map<String, String> =
            requireNotNull(FreeMarkerTestConfiguration::class.java.getResource("/sql/insert_localisation.sql"))
                .readText()
                .let { sql -> LOCALISATION_INSERT.findAll(sql).associate { it.groupValues[1] to it.groupValues[2] } }
    }
}
