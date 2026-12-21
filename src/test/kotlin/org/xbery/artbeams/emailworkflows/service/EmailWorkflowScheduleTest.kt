package org.xbery.artbeams.emailworkflows.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowStep
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

class EmailWorkflowScheduleTest :
    StringSpec({
        val prague = ZoneId.of("Europe/Prague")
        val nine = LocalTime.of(9, 0)

        fun fixed(days: Int, time: LocalTime = nine) = EmailWorkflowStep("step", "template", 0, 0, days, time)

        "schedules a relative step from product acquisition time" {
            val acquired = Instant.parse("2026-10-27T10:00:00Z")
            EmailWorkflowSchedule.dueAt(acquired, EmailWorkflowStep("step", "template", 0, 1440), ZoneOffset.UTC) shouldBe
                Instant.parse("2026-10-28T10:00:00Z")
        }

        "relative step with zero delay is due immediately" {
            val triggered = Instant.parse("2026-12-21T22:15:00Z")
            EmailWorkflowSchedule.dueAt(triggered, EmailWorkflowStep("step", "template", 0, 0), prague) shouldBe triggered
        }

        "relative step adds calendar days in the workflow zone across DST change" {
            // 2027-03-27 12:00 CET (UTC+1) + 1 day = 2027-03-28 12:00 CEST (UTC+2), i.e. only 23 hours later
            val triggered = Instant.parse("2027-03-27T11:00:00Z")
            EmailWorkflowSchedule.dueAt(triggered, EmailWorkflowStep("step", "template", 0, 30, 1), prague) shouldBe
                Instant.parse("2027-03-28T10:30:00Z")
        }

        "fixed time step is sent on the offset day at the local time in winter" {
            val triggered = Instant.parse("2026-12-21T14:00:00Z") // 15:00 CET
            EmailWorkflowSchedule.dueAt(triggered, fixed(3), prague) shouldBe Instant.parse("2026-12-24T08:00:00Z")
        }

        "fixed time step is sent at the same local time in summer" {
            val triggered = Instant.parse("2027-06-01T05:00:00Z") // 07:00 CEST
            EmailWorkflowSchedule.dueAt(triggered, fixed(2), prague) shouldBe Instant.parse("2027-06-03T07:00:00Z")
        }

        "fixed time keeps local time when the offset crosses the spring DST change" {
            val triggered = Instant.parse("2027-03-26T12:00:00Z") // Friday 13:00 CET
            EmailWorkflowSchedule.dueAt(triggered, fixed(3), prague) shouldBe Instant.parse("2027-03-29T07:00:00Z")
        }

        "fixed time on day zero later today is sent today" {
            val triggered = Instant.parse("2026-12-21T06:00:00Z") // 07:00 CET
            EmailWorkflowSchedule.dueAt(triggered, fixed(0), prague) shouldBe Instant.parse("2026-12-21T08:00:00Z")
        }

        "fixed time on day zero that already passed moves to the next day" {
            val triggered = Instant.parse("2026-12-21T14:00:00Z") // 15:00 CET
            EmailWorkflowSchedule.dueAt(triggered, fixed(0), prague) shouldBe Instant.parse("2026-12-22T08:00:00Z")
        }

        "fixed time exactly at the trigger time moves to the next day" {
            val triggered = Instant.parse("2026-12-21T08:00:00Z") // 09:00 CET
            EmailWorkflowSchedule.dueAt(triggered, fixed(0), prague) shouldBe Instant.parse("2026-12-22T08:00:00Z")
        }

        "uses the local date of the workflow zone, not UTC" {
            val triggered = Instant.parse("2026-12-21T23:30:00Z") // already 2026-12-22 00:30 CET
            EmailWorkflowSchedule.dueAt(triggered, fixed(1), prague) shouldBe Instant.parse("2026-12-23T08:00:00Z")
        }

        "local time in the spring DST gap is moved forward by the gap length" {
            val triggered = Instant.parse("2027-03-27T12:00:00Z")
            EmailWorkflowSchedule.dueAt(triggered, fixed(1, LocalTime.of(2, 30)), prague) shouldBe
                Instant.parse("2027-03-28T01:30:00Z") // 03:30 CEST
        }

        "local time in the autumn DST overlap uses the earlier offset" {
            val triggered = Instant.parse("2027-10-30T12:00:00Z")
            EmailWorkflowSchedule.dueAt(triggered, fixed(1, LocalTime.of(2, 30)), prague) shouldBe
                Instant.parse("2027-10-31T00:30:00Z") // 02:30 CEST (+02:00)
        }

        "now within the send window returns null" {
            EmailWorkflowSchedule.nextSendWindowStart(Instant.parse("2026-12-21T08:00:00Z"), nine, prague) shouldBe null
            EmailWorkflowSchedule.nextSendWindowStart(Instant.parse("2026-12-21T10:59:00Z"), nine, prague) shouldBe null
        }

        "late delivery after the send window moves to the next day" {
            EmailWorkflowSchedule.nextSendWindowStart(Instant.parse("2026-12-21T22:00:00Z"), nine, prague) shouldBe
                Instant.parse("2026-12-22T08:00:00Z")
        }

        "delivery before the send window waits for the window today" {
            EmailWorkflowSchedule.nextSendWindowStart(Instant.parse("2026-12-21T03:00:00Z"), nine, prague) shouldBe
                Instant.parse("2026-12-21T08:00:00Z")
        }

        "send window that starts in the evening continues after midnight" {
            val time = LocalTime.of(22, 30)
            EmailWorkflowSchedule.nextSendWindowStart(Instant.parse("2026-12-21T23:00:00Z"), time, prague) shouldBe null
            EmailWorkflowSchedule.nextSendWindowStart(Instant.parse("2026-12-22T01:00:00Z"), time, prague) shouldBe
                Instant.parse("2026-12-22T21:30:00Z")
        }

        "rejects a negative workflow delay" {
            shouldThrow<IllegalArgumentException> { EmailWorkflowStep("step", "template", 0, -1) }
        }

        "rejects delay days out of range" {
            shouldThrow<IllegalArgumentException> { EmailWorkflowStep("step", "template", 0, 0, -1) }
            shouldThrow<IllegalArgumentException> { EmailWorkflowStep("step", "template", 0, 0, 3651) }
        }

        "rejects delay minutes combined with a fixed send time" {
            shouldThrow<IllegalArgumentException> { EmailWorkflowStep("step", "template", 0, 10, 1, nine) }
        }
    })
