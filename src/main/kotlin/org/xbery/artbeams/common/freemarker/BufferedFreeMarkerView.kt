package org.xbery.artbeams.common.freemarker

import freemarker.template.SimpleHash
import freemarker.template.Template
import org.springframework.web.servlet.view.freemarker.FreeMarkerView
import java.io.StringWriter
import jakarta.servlet.http.HttpServletResponse

/**
 * FreeMarker view that writes to the response only after the whole template was rendered successfully.
 * @author Radek Beran
 */
open class BufferedFreeMarkerView : FreeMarkerView() {

    override fun processTemplate(template: Template, model: SimpleHash, response: HttpServletResponse) {
        // Reason: A failure in the middle of a page must leave the response uncommitted,
        // so the user gets the friendly error page with status 500 instead of a truncated page with status 200.
        val buffer = StringWriter(INITIAL_BUFFER_SIZE)
        val environment = template.createProcessingEnvironment(model, buffer)
        environment.outputEncoding = response.characterEncoding // needed by the ?url built-in
        environment.process()
        response.writer.write(buffer.toString())
        // Reason: Spring Security writes its headers when the response is committed. Without the flush they would be missing
        // in forwarded responses (403 page), because the container closes the original response after the forward.
        response.writer.flush()
    }

    companion object {
        private const val INITIAL_BUFFER_SIZE = 64 * 1024
    }
}
