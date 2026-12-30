package org.xbery.artbeams.systemevents.service

import feign.FeignException
import feign.Request
import feign.Response
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.xbery.artbeams.systemevents.domain.SystemEventLogEntry
import org.xbery.artbeams.systemevents.domain.SystemEventType
import org.xbery.artbeams.systemevents.repository.SystemEventLogRepository

class SystemEventLogServiceImplTest :
    StringSpec({
        "stored stack trace does not contain the response body of an external service, also in a cause" {
            val request = Request.create(Request.HttpMethod.POST, "https://mail.example", emptyMap(), null, Charsets.UTF_8, null)
            val response = Response
                .builder()
                .status(400)
                .request(request)
                .headers(emptyMap())
                .body("rejected Jana Nova", Charsets.UTF_8)
                .build()
            val stored = slot<SystemEventLogEntry>()
            val repository = mockk<SystemEventLogRepository> { every { create(capture(stored)) } answers { firstArg() } }
            val error = IllegalStateException("Not sent", FeignException.errorStatus("sendMessage", response))

            SystemEventLogServiceImpl(repository).logError(null, SystemEventType.EMAIL_SEND_FAILED, "Failed", error)

            val stackTrace = stored.captured.stackTrace.orEmpty()
            stackTrace shouldContain "Mailgun returned HTTP 400"
            stackTrace shouldContain "SystemEventLogServiceImplTest"
            stackTrace shouldNotContain "Jana Nova"
        }

        "masked address with a long domain fits into the column" {
            val stored = slot<SystemEventLogEntry>()
            val repository = mockk<SystemEventLogRepository> { every { create(capture(stored)) } answers { firstArg() } }

            SystemEventLogServiceImpl(repository).logError(
                null,
                SystemEventType.EMAIL_SEND_FAILED,
                "Failed",
                IllegalStateException("Not sent"),
                entityType = "EMAIL",
                entityId = "jana@${"a".repeat(60)}.example.com"
            )

            val entityId = stored.captured.entityId.orEmpty()
            entityId.length shouldBe 40
            entityId shouldNotContain "jana"
        }
    })
