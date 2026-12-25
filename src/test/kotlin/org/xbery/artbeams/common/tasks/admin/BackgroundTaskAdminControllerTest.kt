package org.xbery.artbeams.common.tasks.admin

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
import org.xbery.artbeams.common.tasks.domain.BackgroundTask
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskLink
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskOverview
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskOverviewItem
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskStatus
import org.xbery.artbeams.common.tasks.service.BackgroundTaskAdminService
import org.xbery.artbeams.users.domain.User
import java.time.Instant

class BackgroundTaskAdminControllerTest :
    StringSpec({
        val context = AnnotationConfigApplicationContext(FreeMarkerTestConfiguration::class.java)
        val freeMarker = context.getBean(freemarker.template.Configuration::class.java).apply { outputEncoding = "UTF-8" }
        afterSpec { context.close() }

        fun item(status: BackgroundTaskStatus, inProgress: Boolean = false, lastError: String? = null, label: String? = null) =
            BackgroundTaskOverviewItem(
                BackgroundTask("t1", "KIND_A", "key-1", null, status, 1200, Instant.EPOCH, Instant.EPOCH, null, null, lastError),
                1500,
                inProgress,
                listOfNotNull(label?.let { BackgroundTaskLink(it, "/admin/orders/o1") })
            )

        fun render(vararg items: BackgroundTaskOverviewItem, total: Long = 1): String = FreeMarkerTemplateUtils.processTemplateIntoString(
            freeMarker.getTemplate("admin/backgroundTasks/backgroundTaskList.ftl"),
            mapOf(
                "resultPage" to ResultPage(items.toList(), Pagination(0, 50).withTotalCount(total)),
                "kinds" to listOf("KIND_A", "KIND_B"),
                "statuses" to BackgroundTaskStatus.entries.map { it.name },
                "selectedKind" to "KIND_A",
                "selectedStatus" to "",
                "_csrf" to mapOf("parameterName" to "_csrf", "token" to "csrf-token"),
                "_cspNonce" to "n",
                "_url" to "/",
                "xlat" to FreeMarkerTestConfiguration.defaultLocalisations()
            )
        )

        "failed task has its error, link and both actions with CSRF tokens" {
            val html = render(item(BackgroundTaskStatus.FAILED, lastError = "HTTP 500 <b>", label = "Order <1>"), total = 5000)

            html shouldContain "<a href=\"/admin/orders/o1\">Order &lt;1&gt;</a>"
            html shouldContain "HTTP 500 &lt;b&gt;"
            html shouldContain "1200 / 1500"
            html shouldContain "action=\"/admin/background-tasks/t1/restart?kind=KIND_A&amp;status=\" method=\"POST\""
            html shouldContain "action=\"/admin/background-tasks/t1/cancel?kind=KIND_A&amp;status=\" method=\"POST\""
            Regex("/t1/(restart|cancel)[^>]*>\\s*<input type=\"hidden\" name=\"_csrf\" value=\"csrf-token\"").findAll(html).count() shouldBe 2
            html shouldContain "<option value=\"KIND_A\" selected>"
            html shouldContain "?limit=50&amp;kind=KIND_A&amp;status=&amp;offset=4950\""
        }

        "actions correspond to the state of the task" {
            render(item(BackgroundTaskStatus.PENDING)).let {
                it shouldContain "Waiting"
                it shouldContain "/t1/cancel"
                it shouldNotContain "/t1/restart"
                it shouldContain "key-1"
            }
            render(item(BackgroundTaskStatus.PENDING, inProgress = true)).let {
                it shouldContain "In progress"
                it shouldNotContain "/t1/"
            }
            render(item(BackgroundTaskStatus.PENDING, lastError = "x")) shouldContain "Failed, will be repeated"
            render(item(BackgroundTaskStatus.DONE)) shouldNotContain "/t1/"
            render(item(BackgroundTaskStatus.CANCELLED)) shouldNotContain "/t1/"
            render(total = 0) shouldContain "No tasks found."
        }

        val service = mockk<BackgroundTaskAdminService>()
        val components = mockk<ControllerComponents>(relaxed = true)
        val controller = BackgroundTaskAdminController(service, components)
        val request = MockHttpServletRequest()

        "restart and cancel need a logged administrator and keep the filter" {
            val attributes = RedirectAttributesModelMap()
            every { components.getLoggedUser(request) } returns null
            (controller.restart(request, attributes, "t1", "", "") as ModelAndView).status?.value() shouldBe 401
            (controller.cancel(request, attributes, "t1", "", "") as ModelAndView).status?.value() shouldBe 401
            verify(exactly = 0) { service.restartFailed(any(), any()) }
            verify(exactly = 0) { service.cancel(any(), any()) }

            every { components.getLoggedUser(request) } returns
                User(AssetAttributes("admin-1", Instant.EPOCH, "x", Instant.EPOCH, "x"), "admin", "", "", "", null, emptyList())
            every { service.restartFailed("t1", "admin-1") } returns true
            every { service.cancel("t1", "admin-1") } returns false

            controller.restart(request, attributes, "t1", "A&b={c}", "FAILED") shouldBe
                "redirect:/admin/background-tasks?kind=A%26b%3D%7Bc%7D&status=FAILED"
            attributes.flashAttributes["infoMessage"].toString() shouldContain "started again"
            controller.cancel(request, attributes, "t1", "", "") shouldBe "redirect:/admin/background-tasks"
            attributes.flashAttributes["infoMessage"].toString() shouldContain "was not cancelled"
        }

        "wrong parameters of the list are limited or refused" {
            every { service.findTasks(any(), any(), any()) } returns BackgroundTaskOverview(ResultPage(emptyList(), Pagination(0, 1, 0)), emptyList())

            (controller.list(request, -5, 100_000, "", "FAILED") as ModelAndView).viewName shouldBe "admin/backgroundTasks/backgroundTaskList"
            verify { service.findTasks(Pagination(0, 200), null, BackgroundTaskStatus.FAILED) }
            (controller.list(request, 0, 50, "", "NONSENSE") as ModelAndView).status?.value() shouldBe 400
        }
    })
