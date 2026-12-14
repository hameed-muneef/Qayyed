package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EntryDatesTest {
    @Test fun noDueDateIsAlwaysAllowed() {
        assertTrue(EntryDates.dueIsAllowed("2026-12-14", null))
    }

    @Test fun aDueDateOnTheSameDayIsAllowed() {
        assertTrue(EntryDates.dueIsAllowed("2026-12-14", "2026-12-14"))
    }

    @Test fun aDueDateAfterTheEntryIsAllowed() {
        assertTrue(EntryDates.dueIsAllowed("2026-12-14", "2027-01-14"))
        assertTrue(EntryDates.dueIsAllowed("2026-12-31", "2027-01-01"), "across a year end")
    }

    @Test fun aDueDateBeforeTheEntryIsRefused() {
        assertFalse(EntryDates.dueIsAllowed("2026-12-14", "2026-12-13"))
        assertFalse(EntryDates.dueIsAllowed("2026-12-14", "2025-12-14"), "a mistyped year, the case the rule exists for")
    }

    @Test fun theComparisonIsTheTextOneThatIsoDatesAllow() {
        // The whole rule leans on ISO dates comparing correctly as text; this pins that it does at the edges that matter.
        assertTrue("2026-02-28" < "2026-03-01")
        assertTrue("2026-09-30" < "2026-10-01")
        assertFalse(EntryDates.dueIsAllowed("2026-03-01", "2026-02-28"))
    }
}
