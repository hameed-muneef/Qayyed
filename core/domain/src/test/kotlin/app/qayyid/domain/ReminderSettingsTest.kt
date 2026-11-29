package app.qayyid.domain

import app.qayyid.domain.ReminderSettings.Change
import app.qayyid.domain.ReminderSettings.Reason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReminderSettingsTest {
    private val today = "2026-11-29"
    private val key = CollectionReminders.stateKey("p1", Side.RECEIVABLE, "YER")
    private fun ok(c: Change): ReminderSettings = (c as Change.Ok).settings
    private fun rejected(c: Change): Reason = (c as Change.Rejected).reason

    /** Open since January: old enough to be in the 91+ bucket, never reminded. */
    private val oldItem = CollectionReminders.OpenItem("p1", Side.RECEIVABLE, "YER", "2026-01-01", 10_000)
    /** Four days old: still in the 0-30 bucket. */
    private val freshItem = CollectionReminders.OpenItem("p1", Side.RECEIVABLE, "YER", "2026-11-25", 10_000)

    @Test fun defaultsMatchTheReminderRules() {
        val s = ReminderSettings()
        assertTrue(s.enabled)
        assertEquals(CollectionReminders.DEFAULT_INTERVAL_DAYS, s.effectiveIntervalDays(key))
        assertTrue(s.active(key))
        assertEquals(CollectionReminders.ReminderState(), s.state(key))
    }

    @Test fun intervalIsSavedClearedAndBounded() {
        val s = ok(ReminderSettings().withInterval(key, 14))
        assertEquals(14, s.effectiveIntervalDays(key))
        assertEquals(CollectionReminders.DEFAULT_INTERVAL_DAYS, ok(s.withInterval(key, null)).effectiveIntervalDays(key))
        assertEquals(Reason.INVALID_INTERVAL, rejected(ReminderSettings().withInterval(key, 0)))
        assertEquals(Reason.INVALID_INTERVAL, rejected(ReminderSettings().withInterval(key, -3)))
        assertEquals(Reason.INVALID_INTERVAL, rejected(ReminderSettings().withInterval(key, 366)))
        assertEquals(1, ok(ReminderSettings().withInterval(key, 1)).effectiveIntervalDays(key))
        assertEquals(365, ok(ReminderSettings().withInterval(key, 365)).effectiveIntervalDays(key))
    }

    @Test fun snoozeIsInclusiveAndChecked() {
        val s = ok(ReminderSettings().withSnoozeUntil(key, today, today))
        assertEquals(today, s.state(key).snoozedUntil)
        assertEquals(Reason.SNOOZE_IN_THE_PAST, rejected(ReminderSettings().withSnoozeUntil(key, "2026-11-28", today)))
        assertEquals(Reason.INVALID_DATE, rejected(ReminderSettings().withSnoozeUntil(key, "29/11/2026", today)))
        assertEquals(Reason.INVALID_DATE, rejected(ReminderSettings().withSnoozeUntil(key, "2026-02-30", today)))
        assertEquals(Reason.SNOOZE_TOO_LONG, rejected(ReminderSettings().withSnoozeUntil(key, "2027-12-31", today)))
    }

    @Test fun snoozeInDaysCountsFromToday() {
        val s = ok(ReminderSettings().withSnoozeDays(key, 3, today))
        assertEquals("2026-12-02", s.state(key).snoozedUntil)
        assertEquals(Reason.INVALID_INTERVAL, rejected(ReminderSettings().withSnoozeDays(key, 0, today)))
        assertEquals(Reason.INVALID_INTERVAL, rejected(ReminderSettings().withSnoozeDays(key, 366, today)))
    }

    @Test fun dismissAndResume() {
        val s = ReminderSettings().withDismissed(key)
        assertFalse(s.active(key))
        assertTrue(s.state(key).dismissed)
        // A dismissal clears a snooze, and a new debt does not bring the account back.
        assertEquals(null, ReminderSettings().let { ok(it.withSnoozeDays(key, 5, today)) }.withDismissed(key).state(key).snoozedUntil)
        assertTrue(s.withResumed(key).active(key))
    }

    @Test fun firedClearsTheSnoozeAndSetsTheDate() {
        val s = ok(ReminderSettings().withSnoozeDays(key, 5, today)).withFired(key, today)
        assertEquals(today, s.state(key).lastRemindedAt)
        assertNull(s.state(key).snoozedUntil)
        // A malformed date changes nothing at all.
        assertEquals(s, s.withFired(key, "yesterday"))
    }

    @Test fun masterSwitchStopsEverything() {
        val s = ReminderSettings().withEnabled(false)
        assertFalse(s.active(key))
        assertTrue(s.dueKeys(listOf(oldItem), today).isEmpty())
        assertNull(s.nextReminderDate(key, listOf(oldItem), today))
    }

    @Test fun anOldUnremindedAccountIsDue() {
        val s = ReminderSettings()
        assertEquals(listOf(key), s.dueKeys(listOf(oldItem), today))
        assertEquals(today, s.nextReminderDate(key, listOf(oldItem), today))
        assertTrue(s.dueKeys(listOf(freshItem), today).isEmpty())
        assertEquals("2026-12-26", s.nextReminderDate(key, listOf(freshItem), today))
    }

    @Test fun snoozeAndIntervalMoveTheNextDate() {
        val snoozed = ok(ReminderSettings().withSnoozeUntil(key, "2026-12-10", today))
        assertEquals("2026-12-10", snoozed.nextReminderDate(key, listOf(oldItem), today))
        val reminded = ReminderSettings().withFired(key, today)
        assertEquals("2026-12-06", reminded.nextReminderDate(key, listOf(oldItem), today))
        val everyTwo = ok(reminded.withInterval(key, 2))
        assertEquals("2026-12-01", everyTwo.nextReminderDate(key, listOf(oldItem), today))
    }

    @Test fun dismissedAccountHasNoNextDate() {
        val s = ReminderSettings().withDismissed(key)
        assertTrue(s.dueKeys(listOf(oldItem), today).isEmpty())
        assertNull(s.nextReminderDate(key, listOf(oldItem), today))
    }

    @Test fun currenciesAndSidesStaySeparate() {
        val other = CollectionReminders.stateKey("p1", Side.RECEIVABLE, "SAR")
        val s = ok(ReminderSettings().withInterval(key, 3))
        assertEquals(3, s.effectiveIntervalDays(key))
        assertEquals(CollectionReminders.DEFAULT_INTERVAL_DAYS, s.effectiveIntervalDays(other))
    }

    @Test fun rowsDescribeTheScreen() {
        val s = ok(ReminderSettings().withInterval(key, 10)).withDismissed(key)
        val row = s.rows(listOf(key)).single()
        assertEquals(key, row.key)
        assertFalse(row.active)
        assertEquals(10, row.intervalDays)
        assertTrue(row.dismissed)
        assertNull(row.snoozedUntil)
    }
}
