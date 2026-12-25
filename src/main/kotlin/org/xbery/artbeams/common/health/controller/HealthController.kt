package org.xbery.artbeams.common.health.controller

import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.info.BuildProperties
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import org.xbery.artbeams.common.health.service.HealthService

/**
 * Public health check for monitoring and for the deploy workflow: 200 when the application runs and its database answers, otherwise 503.
 * The response must not contain any details of the problem. The commit is public, it is the version of the open-source repository.
 * @author Radek Beran
 */
@RestController
class HealthController(
    private val healthService: HealthService,
    buildProperties: ObjectProvider<BuildProperties>
) {
    private val commit: String? = buildProperties.ifAvailable?.get("commit")

    @GetMapping(PATH)
    fun health(): ResponseEntity<Map<String, String>> {
        val healthy = healthService.isHealthy()
        val body = listOfNotNull("status" to if (healthy) "UP" else "DOWN", commit?.let { "commit" to it }).toMap()
        return ResponseEntity
            .status(if (healthy) HttpStatus.OK else HttpStatus.SERVICE_UNAVAILABLE)
            .cacheControl(CacheControl.noStore())
            .body(body)
    }

    companion object {
        const val PATH = "/health"
    }
}
