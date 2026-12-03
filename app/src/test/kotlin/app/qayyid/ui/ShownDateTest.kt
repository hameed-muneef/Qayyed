package app.qayyid.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What a screen shows where a date is read by a person: day/month/year, the shape the documents use, and never ISO.
 *
 * The value behind it stays ISO. A field a person types into, or one whose text is parsed back into a date, must not go
 * through here, so this only covers the read-only displays: the period fields, the date chip, the row dates.
 */
class ShownDateTest {
    @Test fun aDateReadsDayMonthYearWithItsYear() {
        assertEquals("31/1/2026", shownDate("2026-01-31"))
        assertEquals("3/12/2026", shownDate("2026-12-03"))
        assertEquals("9/3/2026", shownDate("2026-03-09"))
    }

    @Test fun noDateShowsNothingRatherThanADashOrAnIsoString() {
        assertEquals("", shownDate(""))
    }

    @Test fun somethingThatIsNotADateIsLeftExactlyAsItIs() {
        assertEquals("غير محدد", shownDate("غير محدد"))
    }
}
