package app.qayyid.ui

import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A row with nothing open has no age, and must not be given one. The -1 sentinel used to render through daysAgo, so a settled party and a
 * party in credit both carried a badge reading «اليوم» - today - as if something had just happened to them.
 */
class AgeBadgeTest {
    @Test fun aSettledRowShowsNoBadge() {
        assertNull("a settled party has nothing open, so it has no age", ageBadgeText(-1L))
    }

    @Test fun aCreditRowShowsNoBadge() {
        assertNull("a party in credit is not owed anything, so it has no age either", ageBadgeText(-1L))
    }

    @Test fun aRowOlderThanTodayShowsItsAge() {
        assertEquals(S.daysAgo(40L), ageBadgeText(40L))
    }

    @Test fun aDebtWrittenTodaySaysToday() {
        // Zero is a real age (written today), and it is the only case that may say «اليوم».
        assertEquals(S.daysAgo(0L), ageBadgeText(0L))
    }
}
