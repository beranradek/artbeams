package org.xbery.artbeams.emailworkflows.service

import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowStep
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Computes send times of workflow steps. Steps use offsets from the trigger time, never from a previous send.
 *
 * DST: [ZonedDateTime.of] moves a local time in a gap (spring) forward by the gap length
 * and uses the earlier offset for a local time in an overlap (autumn).
 */
object EmailWorkflowSchedule {
    /** A fixed time delivery is sent only within this period after its local send time (no e-mails at night). */
    val SEND_WINDOW: Duration = Duration.ofHours(3)

    fun dueAt(triggeredAt: Instant, step: EmailWorkflowStep, zone: ZoneId): Instant {
        val triggered = triggeredAt.atZone(zone)
        val sendTime = step.sendTime
            ?: return triggered
                .plusDays(step.delayDays.toLong())
                .plusMinutes(step.delayMinutes.toLong())
                .toInstant()
        val sendDate = triggered.toLocalDate().plusDays(step.delayDays.toLong())
        val due = at(sendDate, sendTime, zone)
        // Reason: the send time of the day may have already passed (e.g. day 0 at 09:00, download at 15:00).
        return if (due.isAfter(triggeredAt)) due else at(sendDate.plusDays(1), sendTime, zone)
    }

    /**
     * Returns null when [now] is within the send window of [sendTime] (from the send time to [SEND_WINDOW] later),
     * otherwise the start of the next send window.
     */
    fun nextSendWindowStart(now: Instant, sendTime: LocalTime, zone: ZoneId): Instant? {
        val today = now.atZone(zone).toLocalDate()
        // Reason: a window that starts late in the evening can continue after midnight, so check yesterday first.
        for (date in listOf(today.minusDays(1), today)) {
            val start = at(date, sendTime, zone)
            if (!now.isBefore(start) && now.isBefore(start.plus(SEND_WINDOW))) return null
        }
        val todayStart = at(today, sendTime, zone)
        return if (now.isBefore(todayStart)) todayStart else at(today.plusDays(1), sendTime, zone)
    }

    private fun at(date: LocalDate, time: LocalTime, zone: ZoneId): Instant = ZonedDateTime.of(date, time, zone).toInstant()
}
