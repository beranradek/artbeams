package org.xbery.artbeams.emailworkflows.controller

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowRunInfo
import org.xbery.artbeams.emailworkflows.service.EmailWorkflowRunService
import jakarta.servlet.http.HttpServletRequest

class EmailSeriesUnsubscribeControllerTest :
    StringSpec({
        val token = "TOKEN0123456789abcdefghijABCDEFGHIJ0123456"

        class Fixture {
            val runService = mockk<EmailWorkflowRunService>()
            val request = mockk<HttpServletRequest>(relaxed = true)
            val controller = EmailSeriesUnsubscribeController(runService, mockk<ControllerComponents>(relaxed = true))
        }

        "GET only shows the confirmation and does not unsubscribe" {
            val f = Fixture()
            every { f.runService.findByUnsubscribeToken(token) } returns EmailWorkflowRunInfo("run-1", "Spánek", false)

            val page = f.controller.showUnsubscribe(f.request, token)

            page.viewName shouldBe "emailSeries/unsubscribe"
            page.model["found"] shouldBe true
            page.model["cancelled"] shouldBe false
            page.model["productTitle"] shouldBe "Spánek"
            page.model["actionPath"] shouldBe "/email-serie/odhlaseni/$token"
            verify(exactly = 0) { f.runService.unsubscribe(any()) }
        }

        "POST unsubscribes the series" {
            val f = Fixture()
            every { f.runService.unsubscribe(token) } returns EmailWorkflowRunInfo("run-1", "Spánek", true)

            val page = f.controller.unsubscribe(f.request, token)

            page.model["cancelled"] shouldBe true
            page.model["submitted"] shouldBe true
            verify(exactly = 1) { f.runService.unsubscribe(token) }
        }

        "unknown token shows a neutral page" {
            val f = Fixture()
            every { f.runService.unsubscribe("unknown") } returns null

            val page = f.controller.unsubscribe(f.request, "unknown")

            page.model["found"] shouldBe false
            page.model["productTitle"] shouldBe ""
        }
    })
