package org.xbery.artbeams.common.health

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainOnly
import io.kotest.matchers.longs.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.info.BuildProperties
import org.springframework.http.HttpStatus
import org.xbery.artbeams.common.health.controller.HealthController
import org.xbery.artbeams.common.health.repository.HealthRepository
import org.xbery.artbeams.common.health.service.HealthService
import org.xbery.artbeams.common.seo.NoIndexPages
import java.time.Clock
import java.time.Instant
import java.util.Properties
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import kotlin.system.measureTimeMillis

/**
 * @author Radek Beran
 */
class HealthControllerTest :
    StringSpec({
        val repository = mockk<HealthRepository>()
        val clock = mockk<Clock>()

        beforeTest {
            clearMocks(repository, clock)
            every { clock.instant() } returns START
            every { repository.pingDatabase() } returns Unit
        }

        fun controller(service: HealthService = HealthService(repository, clock), commit: String? = null): HealthController {
            val properties = Properties().apply { commit?.let { setProperty("commit", it) } }
            val provider = mockk<ObjectProvider<BuildProperties>> { every { ifAvailable } returns BuildProperties(properties) }
            return HealthController(service, provider)
        }

        "returns 200 with the commit when the database answers and the response must not be cached" {
            val response = controller(commit = "abc123").health()

            response.statusCode shouldBe HttpStatus.OK
            response.body shouldBe mapOf("status" to "UP", "commit" to "abc123")
            response.headers.cacheControl shouldBe "no-store"
            NoIndexPages.contains(HealthController.PATH) shouldBe true
        }

        "returns 503 without details when the database fails" {
            every { repository.pingDatabase() } throws IllegalStateException("password of jdbc:postgresql://host is wrong")

            val response = controller().health()

            response.statusCode shouldBe HttpStatus.SERVICE_UNAVAILABLE
            response.body shouldBe mapOf("status" to "DOWN")
        }

        "does not wait for a database that hangs and does not start another check" {
            val release = CountDownLatch(1)
            every { repository.pingDatabase() } answers { release.await() }
            val controller = controller()

            val elapsed = measureTimeMillis {
                val requests = List(3) { CompletableFuture.supplyAsync({ controller.health().statusCode }, Thread::startVirtualThread) }
                requests.map { it.join() }.shouldContainOnly(HttpStatus.SERVICE_UNAVAILABLE)
            }
            elapsed shouldBeLessThan 6000
            release.countDown()

            verify(exactly = 1) { repository.pingDatabase() }
        }

        "reuses the result for a few seconds, then checks again" {
            val controller = controller()

            repeat(3) { controller.health() }
            verify(exactly = 1) { repository.pingDatabase() }

            every { clock.instant() } returns START.plusSeconds(6)
            every { repository.pingDatabase() } throws IllegalStateException("down")
            controller.health().statusCode shouldBe HttpStatus.SERVICE_UNAVAILABLE
        }
    }) {
    companion object {
        private val START = Instant.parse("2026-12-25T10:00:00Z")
    }
}
