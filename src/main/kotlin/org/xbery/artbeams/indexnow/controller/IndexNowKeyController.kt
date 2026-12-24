package org.xbery.artbeams.indexnow.controller

import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.indexnow.service.IndexNowConfig
import jakarta.servlet.http.HttpServletRequest

/**
 * Serves the key file, search engines verify with it that notifications come from the owner of the website.
 * @author Radek Beran
 */
@Controller
class IndexNowKeyController(
    controllerComponents: ControllerComponents,
    private val config: IndexNowConfig
) : BaseController(controllerComponents) {

    @GetMapping("/{key:[A-Za-z0-9-]+}.txt")
    fun keyFile(request: HttpServletRequest, @PathVariable key: String): Any =
        if (key == config.key) {
            ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(key)
        } else {
            notFound(request)
        }
}
