package app.qayyid.domain

import app.qayyid.domain.CollectionReminders.OpenItem
import app.qayyid.domain.CollectionReminders.ReminderState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A stored reminder state with a date that is not a date must not throw: it reads as no earlier reminder and no snooze. */
class CollectionRemindersBadStateTest {
    private val items = listOf(OpenItem("p1", Side.RECEIVABLE, "YER", "2026-01-01", 5_000L))

    private fun assess(state: ReminderState) =
        CollectionReminders.assess("p1", Side.RECEIVABLE, "YER", items, state, "2026-06-01")

    @Test fun anUnreadableLastRemindedDateMeansNeverReminded() {
        val a = assess(ReminderState(lastRemindedAt = "not-a-date"))
        assertTrue(a.due)
        assertEquals("2026-06-01", a.nextReminderDate)
    }

    @Test fun anUnreadableSnoozeDateMeansNotSnoozed() {
        val a = assess(ReminderState(snoozedUntil = "9999-99-99"))
        assertTrue(a.due)
    }

    @Test fun readableDatesStillBehaveAsBefore() {
        assertTrue(!assess(ReminderState(snoozedUntil = "2026-06-10")).due)
        assertEquals("2026-06-08", assess(ReminderState(lastRemindedAt = "2026-06-01", intervalDays = 7)).nextReminderDate)
    }
}
