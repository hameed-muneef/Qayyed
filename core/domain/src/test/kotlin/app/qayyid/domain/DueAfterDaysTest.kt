package app.qayyid.domain

import app.qayyid.domain.CollectionReminders.OpenItem
import app.qayyid.domain.CollectionReminders.ReminderState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The 9am notification and the "who to remind" list share one threshold (owner: 30 by default, changeable). */
class DueAfterDaysTest {
    private fun a(date: String, today: String, days: Int?) =
        if (days == null) CollectionReminders.assess("p", Side.RECEIVABLE, "YER", listOf(OpenItem("p", Side.RECEIVABLE, "YER", date, 100)), ReminderState(), today)
        else CollectionReminders.assess("p", Side.RECEIVABLE, "YER", listOf(OpenItem("p", Side.RECEIVABLE, "YER", date, 100)), ReminderState(), today, days)

    @Test fun defaultStaysThirtyDays() {
        assertFalse(a("2026-05-01", "2026-05-31", null).due) // 30 days old
        assertTrue(a("2026-05-01", "2026-06-01", null).due)  // 31 days old
        assertEquals(a("2026-05-01", "2026-06-01", null).due, a("2026-05-01", "2026-06-01", 30).due)
    }

    @Test fun shorterThresholdMakesOlderDebtsDueSooner() {
        assertFalse(a("2026-05-01", "2026-05-11", 10).due)
        assertTrue(a("2026-05-01", "2026-05-12", 10).due)
        assertEquals("2026-05-12", a("2026-05-01", "2026-05-05", 10).nextReminderDate)
    }

    @Test fun longerThresholdDelaysTheFirstReminder() {
        assertFalse(a("2026-01-01", "2026-03-10", 90).due) // 68 days
        assertTrue(a("2026-01-01", "2026-04-02", 90).due)  // 91 days
        assertEquals("2026-04-02", a("2026-01-01", "2026-03-10", 90).nextReminderDate)
    }

    @Test fun listAndNotificationAgree() {
        for (days in listOf(5, 30, 60)) for (age in 0..70L) {
            val today = java.time.LocalDate.parse("2026-08-01"); val date = today.minusDays(age).toString()
            val listed = RemindToday.groups(listOf(RemindToday.Row("p", "p", null, "YER", 100, age)), days).isNotEmpty()
            assertEquals(listed, a(date, today.toString(), days).due, "threshold $days age $age")
        }
    }

    @Test fun settingsHolderPassesTheThresholdThrough() {
        val s = ReminderSettings(true, emptyMap())
        val items = listOf(OpenItem("p", Side.RECEIVABLE, "YER", "2026-05-01", 100))
        assertTrue(s.dueKeys(items, "2026-05-12", 10).isNotEmpty())
        assertTrue(s.dueKeys(items, "2026-05-12").isEmpty())
    }
}
