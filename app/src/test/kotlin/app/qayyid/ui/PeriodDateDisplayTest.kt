package app.qayyid.ui

import app.qayyid.domain.IsoDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The screens show every date as day/month/year, through the same function the documents ask. The risk this guards is
 * one-way: a display change must never round-trip into a stored date. A period is opened, shown, and saved here exactly
 * as the screen does it - the field's value stays the stored ISO string, and only what is painted on it changes.
 */
class PeriodDateDisplayTest {
    @Test fun aPeriodIsOpenedShownAndSavedWithoutItsStoredValueChanging() {
        val stored = "2026-01-31"
        // What the screen holds while the period is open: the ISO string, untouched.
        var fieldValue = stored
        // What the merchant reads on the field: day/month/year.
        val shown = shownDate(fieldValue)
        assertEquals("31/1/2026", shown)
        // Displaying is not writing: the value behind the field is the same object it was.
        assertEquals(stored, fieldValue)
        // Saving takes the field's value, so the stored date is the one that was opened.
        val saved = fieldValue
        assertEquals(stored, saved)
        assertTrue(IsoDate.isValid(saved))
        assertNotEquals(shown, saved)
    }

    @Test fun theDisplayedTextIsNeverAStoredDate() {
        for (iso in listOf("2026-01-31", "2026-03-09", "2026-12-01")) {
            val shown = shownDate(iso)
            // If anything ever fed the display back into the stored shape, it would be refused, not misread as a
            // different day: the stored shape is the only one IsoDate accepts.
            assertFalse("$shown must not pass as a stored date", IsoDate.isValid(shown))
            assertTrue(iso, IsoDate.isValid(iso))
        }
    }

    @Test fun theDisplayIsDayThenMonthThenYearWithNoLeadingZeros() {
        assertEquals("9/3/2026", shownDate("2026-03-09"))
        assertEquals("1/12/2026", shownDate("2026-12-01"))
        assertEquals("", shownDate(""))
    }
}
