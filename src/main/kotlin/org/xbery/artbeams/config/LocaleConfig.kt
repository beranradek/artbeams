package org.xbery.artbeams.config

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.LocaleResolver
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver
import org.xbery.artbeams.common.Locales

/**
 * The website is only in Czech, so its locale does not depend on the Accept-Language header. Otherwise clients without
 * the header (e.g. search engine bots) get the locale of the server: English dates and Content-Language "en-US".
 * @author Radek Beran
 */
@Configuration
open class LocaleConfig {

    // Reason: The resolver bean is defined by @EnableWebMvc and cannot be replaced by another bean of the same name.
    @Autowired
    open fun useDefaultLocaleOnly(localeResolver: LocaleResolver) {
        (localeResolver as AcceptHeaderLocaleResolver).apply {
            supportedLocales = listOf(Locales.DEFAULT_LOCALE)
            setDefaultLocale(Locales.DEFAULT_LOCALE)
        }
    }
}
