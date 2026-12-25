package org.xbery.artbeams.orders.admin

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.ui.freemarker.FreeMarkerTemplateUtils
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.freemarker.FreeMarkerTestConfiguration
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.overview.ResultPage
import org.xbery.artbeams.orders.domain.OrderInfo
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.domain.UserInfo
import org.xbery.artbeams.postpayment.domain.PostPaymentTask
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskStatus
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskType
import org.xbery.artbeams.postpayment.service.PostPaymentTaskService
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.systemevents.domain.SystemEventLogEntry
import org.xbery.artbeams.systemevents.domain.SystemEventSeverity
import org.xbery.artbeams.systemevents.domain.SystemEventType
import org.xbery.artbeams.users.domain.User
import java.time.Instant

/** Admin pages where the owner sees failures after a payment, and the action that sends the access e-mail again. */
class OrderAdminPagesTest :
    StringSpec({
        val context = AnnotationConfigApplicationContext(FreeMarkerTestConfiguration::class.java)
        val freeMarker = context.getBean(freemarker.template.Configuration::class.java).apply {
            // Reason: the web view sets it from the response, templates need it to encode URL parameters.
            outputEncoding = "UTF-8"
        }
        afterSpec { context.close() }

        fun render(template: String, model: Map<String, Any?>): String = FreeMarkerTemplateUtils.processTemplateIntoString(
            freeMarker.getTemplate(template),
            model +
                mapOf(
                    "_csrf" to mapOf("parameterName" to "_csrf", "token" to "csrf-token"),
                    "_cspNonce" to "n",
                    "_url" to "/",
                    "xlat" to FreeMarkerTestConfiguration.defaultLocalisations()
                )
        )

        fun order(state: OrderState) =
            OrderInfo("o1", "2612010001", UserInfo("u1", "Jana Nova", "jana@example.com"), Instant.EPOCH, emptyList(), state, Price.ZERO)

        fun task(type: PostPaymentTaskType, status: PostPaymentTaskStatus) =
            PostPaymentTask("t", "o1", type, "o1", status, 3, Instant.EPOCH, null, Instant.EPOCH, "Mailgun returned HTTP 401")

        fun detail(state: OrderState, vararg tasks: PostPaymentTask) = render(
            "admin/orders/orderDetail.ftl",
            mapOf("order" to order(state), "orderStates" to listOf("PAID"), "postPaymentTasks" to tasks.toList(), "maxAttempts" to 10)
        )

        "detail of a paid order shows the failed steps and forms to repeat them" {
            val html = detail(
                OrderState.PAID,
                task(PostPaymentTaskType.ACCESS_EMAIL, PostPaymentTaskStatus.PENDING),
                task(PostPaymentTaskType.MAILING_GROUP, PostPaymentTaskStatus.FAILED)
            )

            html shouldContain "Failed 3/10, will be repeated"
            html shouldContain "Mailgun returned HTTP 401"
            html shouldContain "action=\"/admin/orders/o1/access-email\" method=\"POST\""
            html shouldContain "action=\"/admin/orders/o1/failed-steps\" method=\"POST\""
        }

        "detail of an older paid order without records offers sending, an unpaid order does not" {
            detail(OrderState.SHIPPED) shouldContain "/admin/orders/o1/access-email"
            detail(OrderState.CONFIRMED) shouldNotContain "/admin/orders/o1/access-email"
            detail(OrderState.REFUNDED, task(PostPaymentTaskType.ACCESS_EMAIL, PostPaymentTaskStatus.DONE)) shouldNotContain "access-email"
        }

        "list of orders warns about failed steps" {
            fun list(failed: Map<String, String>, status: PostPaymentTaskStatus) = render(
                "admin/orders/orderList.ftl",
                mapOf(
                    "resultPage" to ResultPage(listOf(order(OrderState.PAID)), Pagination(0, 20).withTotalCount(1)),
                    "orderStates" to listOf("PAID"),
                    "failedOrders" to failed,
                    "accessEmails" to mapOf("o1" to task(PostPaymentTaskType.ACCESS_EMAIL, status)),
                    "maxAttempts" to 10
                )
            )

            val failed = list(mapOf("o1" to "2612010001"), PostPaymentTaskStatus.FAILED)
            failed shouldContain "Paid orders that need your attention"
            failed shouldContain "text-bg-danger\">Failed"
            val done = list(emptyMap(), PostPaymentTaskStatus.DONE)
            done shouldNotContain "need your attention"
            done shouldNotContain "Access e-mail"
        }

        "system events are listed" {
            val event = SystemEventLogEntry(
                "e1",
                Instant.EPOCH,
                SystemEventSeverity.ERROR,
                SystemEventType.POST_PAYMENT_PROCESSING_FAILED,
                null,
                "Access e-mail failed",
                "details",
                "stack",
                "ORDER",
                "o1",
                null,
                null,
                null,
                null
            )
            val html = render(
                "admin/systemEvents/systemEventList.ftl",
                mapOf(
                    "resultPage" to ResultPage(listOf(event), Pagination(0, 50).withTotalCount(120)),
                    "severities" to listOf("ERROR"),
                    "eventTypes" to listOf("POST_PAYMENT_PROCESSING_FAILED"),
                    "selectedSeverity" to "ERROR",
                    "selectedEventType" to "",
                    "selectedStartDate" to "",
                    "selectedEndDate" to ""
                )
            )

            html shouldContain "Access e-mail failed"
            html shouldContain "&amp;severity=ERROR"
            html shouldNotContain "No events found"
        }

        "administrator sends the access e-mail again" {
            val service = mockk<PostPaymentTaskService>()
            val components = mockk<ControllerComponents>(relaxed = true)
            val controller = OrderAdminController(mockk(), mockk(), mockk(), service, components)
            val request = MockHttpServletRequest("POST", "/admin/orders/o1/access-email")
            val attributes = RedirectAttributesModelMap()
            every { service.resendAccessEmail("o1", "admin-1") } returns true

            every { components.getLoggedUser(request) } returns null
            (controller.resendAccessEmail("o1", request, attributes) as ModelAndView).status?.value() shouldBe 401
            verify(exactly = 0) { service.resendAccessEmail(any(), any()) }

            every { components.getLoggedUser(request) } returns
                User(AssetAttributes("admin-1", Instant.EPOCH, "x", Instant.EPOCH, "x"), "admin", "", "", "", null, emptyList())
            controller.resendAccessEmail("o1", request, attributes) shouldBe "redirect:/admin/orders/o1"
            attributes.flashAttributes["infoMessage"].toString() shouldContain "is being sent"
        }
    })
