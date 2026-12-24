package org.xbery.artbeams.common.freemarker

import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.view.freemarker.FreeMarkerViewResolver

/**
 * Configuration of FreeMarker views rendered by Spring MVC.
 * @author Radek Beran
 */
@Configuration
open class FreeMarkerViewConfig(
    viewResolver: FreeMarkerViewResolver
) {
    init {
        viewResolver.setViewClass(BufferedFreeMarkerView::class.java)
    }
}
