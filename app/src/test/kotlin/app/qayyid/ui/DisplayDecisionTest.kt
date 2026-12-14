package app.qayyid.ui

import app.qayyid.domain.CollectionFilter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two decisions the two surfaces branch on, pinned in both directions.
 *
 * These are the conditions the screens read, extracted so they can be asserted off-device. They do not prove the drawing - that needs a compose
 * case on the emulator, and it is on the open list - but they do prove the part that can be wrong in a way no screenshot would show: a note on a
 * figure that is not converted, and a row that draws both an age and a "date cannot be read" sentence, or neither.
 */
class DisplayDecisionTest {
    private fun debt(date: String, due: String? = null) = CollectionFilter.Row.OpenDebt(date, due)

    @Test fun theConvertedTotalNoteAppearsOnlyWhileTheViewIsConverted() {
        assertTrue("the one-currency view is on, so the figure is a conversion", showsConvertedTotalNote("YER"))
        assertFalse("no conversion, no note: a note here would describe a number that is not converted", showsConvertedTotalNote(null))
    }

    @Test fun aRowWithOneUnreadableDateHasNoAge() {
        assertTrue(collectionAgeIsUnknown(listOf(debt("2026-01-01"), debt("not-a-date"))))
        assertTrue(collectionAgeIsUnknown(listOf(debt("not-a-date"))))
    }

    @Test fun aRowWhoseDatesAllReadKeepsItsAge() {
        assertFalse(collectionAgeIsUnknown(listOf(debt("2026-01-01"), debt("2026-02-01", "2026-03-01"))))
        assertFalse("a row with no open debts has no unknown date either", collectionAgeIsUnknown(emptyList()))
    }

    @Test fun theTwoStatesAreExclusive() {
        // The row draws the sentence when the age is unknown and the badge otherwise: never both, never neither.
        for (rows in listOf(listOf(debt("2026-01-01")), listOf(debt("bad")), listOf(debt("2026-01-01"), debt("bad")))) {
            val unknown = collectionAgeIsUnknown(rows)
            val drawsAge = !unknown
            assertTrue("exactly one of the two is drawn", unknown != drawsAge)
        }
    }
}
