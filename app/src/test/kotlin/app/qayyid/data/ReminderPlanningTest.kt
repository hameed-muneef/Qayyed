package app.qayyid.data

import app.qayyid.domain.CollectionReminders
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.TimeZone

/**
 * Reminder planning without a phone: which instant the next reminder is armed for, and whether a second run can remind
 * the same account twice.
 *
 * The alarm is set from LocalClock.nextFireAt, which turns "the next 09:00 local" into epoch millis in the phone's own
 * zone. Everything that can move that instant without the user touching the app is here: a daylight-saving step, the
 * phone's zone changing, and the clock being moved forward or back. Doze, battery managers and whether the system
 * actually delivers the alarm need a device and are out of scope; this is the arithmetic under them.
 *
 * The second half is the guard that makes a re-armed alarm harmless: CollectionReminders records the day a reminder
 * fired, and an account already reminded today is not due again. That is what keeps a repeated wall-clock hour, or an
 * alarm re-armed after the clock moved back, from producing a second reminder the same day.
 */
class ReminderPlanningTest {
    private val savedZone: TimeZone = TimeZone.getDefault()

    @After fun putThePhoneBack() { TimeZone.setDefault(savedZone) }

    private fun phoneIn(zone: String) { TimeZone.setDefault(TimeZone.getTimeZone(zone)) }

    private fun localOf(millis: Long, zone: String) = Instant.ofEpochMilli(millis).atZone(ZoneId.of(zone))

    private fun millisOf(instant: String) = Instant.parse(instant).toEpochMilli()

    // ---- the fire instant -------------------------------------------------------------------------------------------

    /** US DST starts on 2026-03-08: the 09:00 reminder is still 09:00 by the clock, an hour earlier by the sun. */
    @Test fun theReminderLandsOnTheIntendedDayAcrossSpringForward() {
        phoneIn("America/New_York")
        val now = LocalDateTime.of(2026, 3, 7, 20, 0) // the evening before the change
        val fire = LocalClock.nextFireAt(LocalTime.of(9, 0), now)
        val at = localOf(fire, "America/New_York")
        assertEquals(LocalDate.of(2026, 3, 8), at.toLocalDate())
        assertEquals(LocalTime.of(9, 0), at.toLocalTime())
        // 09:00 on the day the clocks went forward is 13:00 UTC, not 14:00.
        assertEquals(millisOf("2026-03-08T13:00:00Z"), fire)
        // 12 hours of real time, not 13: the day it fires is 23 hours long.
        assertEquals(12 * 3600_000L, fire - now.atZone(ZoneId.of("America/New_York")).toInstant().toEpochMilli())
    }

    /** US DST ends on 2026-11-01: the same 09:00, one hour later by the sun. */
    @Test fun theReminderLandsOnTheIntendedDayAcrossFallBack() {
        phoneIn("America/New_York")
        val now = LocalDateTime.of(2026, 10, 31, 20, 0)
        val fire = LocalClock.nextFireAt(LocalTime.of(9, 0), now)
        val at = localOf(fire, "America/New_York")
        assertEquals(LocalDate.of(2026, 11, 1), at.toLocalDate())
        assertEquals(LocalTime.of(9, 0), at.toLocalTime())
        assertEquals(millisOf("2026-11-01T14:00:00Z"), fire)
        assertEquals(14 * 3600_000L, fire - now.atZone(ZoneId.of("America/New_York")).toInstant().toEpochMilli())
    }

    /** A customer's own reminder time is planned the same way as the default one. */
    @Test fun aCustomersOwnTimeIsPlannedInTheirOwnZone() {
        phoneIn("Africa/Cairo")
        val fire = LocalClock.nextFireAt(LocalTime.of(17, 30), LocalDateTime.of(2026, 6, 1, 9, 0))
        val at = localOf(fire, "Africa/Cairo")
        assertEquals(LocalDate.of(2026, 6, 1), at.toLocalDate())
        assertEquals(LocalTime.of(17, 30), at.toLocalTime())
    }

    /** The phone's zone changes (travel, or the user sets it): the reminder follows the phone, not the old zone. */
    @Test fun aZoneChangeMovesTheInstantAndKeepsTheWallClock() {
        val now = LocalDateTime.of(2026, 6, 1, 8, 0)
        phoneIn("America/New_York")
        val inNewYork = LocalClock.nextFireAt(LocalTime.of(9, 0), now)
        phoneIn("Africa/Cairo")
        val inCairo = LocalClock.nextFireAt(LocalTime.of(9, 0), now)
        assertEquals(LocalTime.of(9, 0), localOf(inNewYork, "America/New_York").toLocalTime())
        assertEquals(LocalTime.of(9, 0), localOf(inCairo, "Africa/Cairo").toLocalTime())
        // Same wall clock, different instant: the alarm is planned from the zone the phone is in now.
        assertTrue("the two zones do not give the same instant", inNewYork != inCairo)
        assertEquals(
            "Cairo 09:00 is 06:00 UTC in June, New York 09:00 is 13:00 UTC",
            millisOf("2026-06-01T06:00:00Z"), inCairo,
        )
        assertEquals(millisOf("2026-06-01T13:00:00Z"), inNewYork)
    }

    /** The clock is moved forward past the fire time: the next reminder is tomorrow's, not a second one today. */
    @Test fun aClockMovedForwardPlansTomorrowRatherThanAgain() {
        phoneIn("America/New_York")
        val now = LocalDateTime.of(2026, 5, 10, 10, 0) // 09:00 already passed
        val fire = LocalClock.nextFireAt(LocalTime.of(9, 0), now)
        assertEquals(LocalDate.of(2026, 5, 11), localOf(fire, "America/New_York").toLocalDate())
        assertTrue("the alarm is never set in the past", fire > now.atZone(ZoneId.of("America/New_York")).toInstant().toEpochMilli())
    }

    /** The clock is moved back before the fire time: the alarm is re-armed for today, and the guard below is why that is safe. */
    @Test fun aClockMovedBackReArmsToday() {
        phoneIn("America/New_York")
        val now = LocalDateTime.of(2026, 5, 10, 8, 0)
        val fire = LocalClock.nextFireAt(LocalTime.of(9, 0), now)
        assertEquals(LocalDate.of(2026, 5, 10), localOf(fire, "America/New_York").toLocalDate())
        assertEquals(LocalTime.of(9, 0), localOf(fire, "America/New_York").toLocalTime())
    }

    /**
     * In the repeated hour at fall-back the same wall clock comes twice. The planner resolves an ambiguous local time to
     * the earlier offset, so once 01:30 has been armed the next fire is the following day, never the repeated 01:30 an
     * hour later: the repeated hour cannot arm the same wall clock twice.
     */
    @Test fun theRepeatedHourOfFallBackCannotArmTheSameWallClockTwice() {
        phoneIn("America/New_York")
        val zone = ZoneId.of("America/New_York")
        val firstPass = LocalClock.nextFireAt(LocalTime.of(1, 30), LocalDateTime.of(2026, 11, 1, 1, 0))
        assertEquals(LocalDate.of(2026, 11, 1), localOf(firstPass, "America/New_York").toLocalDate())
        assertEquals(LocalTime.of(1, 30), localOf(firstPass, "America/New_York").toLocalTime())
        // An hour later the clock still reads 01:xx, and the same 01:30 is already behind it.
        val secondPass = LocalClock.nextFireAt(LocalTime.of(1, 30), LocalDateTime.of(2026, 11, 1, 1, 45))
        assertEquals(
            "the repeated hour does not produce a second fire of the same wall clock",
            LocalDate.of(2026, 11, 2), localOf(secondPass, "America/New_York").toLocalDate(),
        )
        // The two readings that share a wall clock on that day are still one calendar day, which the day guard keys on.
        val earlier = LocalDateTime.of(2026, 11, 1, 1, 30).atZone(zone)
        val later = earlier.withLaterOffsetAtOverlap()
        assertEquals(earlier.toLocalDate(), later.toLocalDate())
        assertEquals(3600_000L, later.toInstant().toEpochMilli() - earlier.toInstant().toEpochMilli())
    }

    // ---- nothing fires twice ----------------------------------------------------------------------------------------

    private val debt = CollectionReminders.OpenItem("p1", Side.RECEIVABLE, "YER", "2026-01-01", 8_000_000)

    private fun assess(state: CollectionReminders.ReminderState, today: String) =
        CollectionReminders.assess("p1", Side.RECEIVABLE, "YER", listOf(debt), state, today)

    @Test fun anAccountThatHasNotBeenRemindedIsDue() {
        assertTrue(assess(CollectionReminders.ReminderState(), "2026-05-10").due)
    }

    @Test fun anAccountAlreadyRemindedTodayIsNotDueAgain() {
        val state = CollectionReminders.recordFired(CollectionReminders.ReminderState(), "2026-05-10")
        val a = assess(state, "2026-05-10")
        assertFalse("the second run of the same day is quiet", a.due)
        assertEquals("and it names the next day it may fire", "2026-05-17", a.nextReminderDate)
    }

    /**
     * The two halves together: the clock moved back re-arms today's 09:00 (see above), the recorded fire makes that run
     * quiet, and the account is due again exactly one interval later. This is the case a merchant would report as
     * "it reminded me twice" if either half were missing.
     */
    @Test fun aReArmedAlarmForADayAlreadyRemindedStaysQuiet() {
        phoneIn("America/New_York")
        val fired = CollectionReminders.recordFired(CollectionReminders.ReminderState(), "2026-05-10")
        // The clock is now moved back to 08:00 the same day, so nextFireAt arms today 09:00 again.
        val fire = LocalClock.nextFireAt(LocalTime.of(9, 0), LocalDateTime.of(2026, 5, 10, 8, 0))
        assertEquals(LocalDate.of(2026, 5, 10), localOf(fire, "America/New_York").toLocalDate())
        // When that alarm runs, the day it is running for is the day already recorded.
        val today = localOf(fire, "America/New_York").toLocalDate().toString()
        assertFalse("the re-armed alarm reminds nobody", assess(fired, today).due)
        // The next day it is due again, on its own interval.
        assertTrue(assess(fired, "2026-05-17").due)
        assertFalse(assess(fired, "2026-05-16").due)
    }

    /** A customer who chose a weekday is only planned on that day, however many times the app runs. */
    @Test fun aChosenWeekdayKeepsTheOtherDaysQuiet() {
        val sunday = CollectionReminders.ReminderState(dayOfWeek = 7)
        assertTrue(CollectionReminders.isScheduledFor(sunday, LocalDate.of(2026, 5, 10), LocalTime.of(9, 0)))
        assertFalse(CollectionReminders.isScheduledFor(sunday, LocalDate.of(2026, 5, 11), LocalTime.of(9, 0)))
        // ...and only at their own time, so a run at another hour of the day does not remind them.
        val late = CollectionReminders.ReminderState(timeOfDay = "17:30")
        assertFalse(CollectionReminders.isScheduledFor(late, LocalDate.of(2026, 5, 10), LocalTime.of(9, 0)))
        assertTrue(CollectionReminders.isScheduledFor(late, LocalDate.of(2026, 5, 10), LocalTime.of(17, 30)))
    }
}
