package app.qayyid.domain

import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A customer can be set to a reminder day and time; an account without one keeps the old behaviour exactly. */
class ReminderScheduleTest {
    private val monday = LocalDate.parse("2026-11-30") // ISO day 1
    private val saturday = LocalDate.parse("2026-12-05") // ISO day 6
    private val nine = LocalTime.parse(CollectionReminders.FIRE_TIME_LOCAL)

    @Test fun noChoiceMeansAnyDayAtTheDefaultTime() {
        val s = CollectionReminders.ReminderState()
        assertTrue(CollectionReminders.isScheduledFor(s, monday, nine))
        assertTrue(CollectionReminders.isScheduledFor(s, saturday, nine))
        assertFalse(CollectionReminders.isScheduledFor(s, monday, LocalTime.parse("09:01")))
        assertEquals(CollectionReminders.FIRE_TIME_LOCAL, CollectionReminders.scheduleTime(s))
    }

    @Test fun aChosenDayGatesTheReminder() {
        val s = CollectionReminders.ReminderState(dayOfWeek = 6)
        assertTrue(CollectionReminders.isScheduledFor(s, saturday, nine))
        assertFalse(CollectionReminders.isScheduledFor(s, monday, nine))
    }

    @Test fun aChosenTimeGatesTheReminder() {
        val s = CollectionReminders.ReminderState(timeOfDay = "17:30")
        assertEquals("17:30", CollectionReminders.scheduleTime(s))
        assertTrue(CollectionReminders.isScheduledFor(s, monday, LocalTime.parse("17:30")))
        assertFalse(CollectionReminders.isScheduledFor(s, monday, nine))
    }

    @Test fun dayAndTimeTogether() {
        val s = CollectionReminders.ReminderState(dayOfWeek = 6, timeOfDay = "20:15")
        assertTrue(CollectionReminders.isScheduledFor(s, saturday, LocalTime.parse("20:15")))
        assertFalse(CollectionReminders.isScheduledFor(s, saturday, LocalTime.parse("20:16")))
        assertFalse(CollectionReminders.isScheduledFor(s, monday, LocalTime.parse("20:15")))
    }

    @Test fun everyChosenTimeIsScheduledAndTheDefaultAlwaysIs() {
        val states = listOf(
            CollectionReminders.ReminderState(),
            CollectionReminders.ReminderState(timeOfDay = "17:30"),
            CollectionReminders.ReminderState(timeOfDay = "07:00"),
            CollectionReminders.ReminderState(timeOfDay = "17:30"), // duplicate collapses
        )
        assertEquals(listOf("07:00", "09:00", "17:30"), CollectionReminders.scheduledTimes(states))
        assertEquals(listOf(CollectionReminders.FIRE_TIME_LOCAL), CollectionReminders.scheduledTimes(emptyList()))
    }

    @Test fun theExistingIntervalAndSnoozeRulesAreUntouchedByTheSchedule() {
        // A per-customer interval still decides WHETHER an account is due; the schedule only decides WHEN on a due day.
        val items = listOf(CollectionReminders.OpenItem("p1", Side.RECEIVABLE, "EGP", "2026-09-01", 5000))
        val fresh = CollectionReminders.assessAll(items, emptyMap(), monday.toString())
        assertEquals(1, fresh.size)
        assertTrue(fresh[0].due)
        val snoozed = mapOf(CollectionReminders.stateKey("p1", Side.RECEIVABLE, "EGP") to CollectionReminders.ReminderState(snoozedUntil = "2026-12-10"))
        assertFalse(CollectionReminders.assessAll(items, snoozed, monday.toString())[0].due)
    }
}
