package app.qayyid.domain

import app.qayyid.domain.CollectionReminders.OpenItem
import app.qayyid.domain.CollectionReminders.ReminderState
import kotlin.test.Test
import kotlin.test.assertNull

class InvalidDateItemsTest {
    @Test fun anItemWithAnInvalidDateIsIgnoredNotACrash() {
        val a = CollectionReminders.assess("p", Side.RECEIVABLE, "YER", listOf(OpenItem("p", Side.RECEIVABLE, "YER", "2026-02-30", 100)), ReminderState(), "2026-11-29")
        assertNull(a.oldestOpenDate)
    }
}
