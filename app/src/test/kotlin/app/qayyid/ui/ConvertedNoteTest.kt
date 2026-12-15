package app.qayyid.ui

import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A converted total that is short says so, and says why.
 *
 * The People rows used the short «بدون سعر صرف» beside the figure, which reads as a note about the rate rather than as "this total leaves a
 * currency out". They also had no line at all for an amount too large to represent, so the two reasons a total can be short were told the
 * same way - or not at all.
 */
class ConvertedNoteTest {
    @Test fun aMissingRateNamesTheCurrencyAndSaysItIsNotCounted() {
        val note = missingNote(listOf("USD"))!!
        assertEquals(S.noRateFor(S.currencyShort("USD")), note)
        assertTrue("the currency is named", note.contains(S.currencyShort("USD")))
        assertTrue("and the line says it is not in the total", note.contains(S.noRateTail))
    }

    @Test fun aCurrencyTooLargeToRepresentIsNotReportedAsAMissingRate() {
        val missing = missingNote(listOf("USD"))!!
        val tooLarge = tooLargeNote(listOf("USD"))!!
        assertNotEquals("the two reasons are different facts and must read differently", missing, tooLarge)
        assertTrue("the too-large line names the currency too", tooLarge.contains(S.currencyShort("USD")))
    }

    @Test fun nothingIsDrawnWhenNothingWasLeftOut() {
        assertEquals(null, missingNote(emptyList()))
        assertEquals(null, missingNote(null))
        assertEquals(null, tooLargeNote(emptyList()))
        assertEquals(null, tooLargeNote(null))
    }

    @Test fun theNoteMovesUnderTheRowOnlyAtLargeText() {
        // Ordinary type: the note stays in the amount column, where it has always been. Large type: it moves under the row, full width, so
        // the sentence is shown whole instead of clipped - and nothing is dropped to make it fit.
        assertEquals(false, peopleNotesUnderRow(1.0f))
        assertEquals(false, peopleNotesUnderRow(1.3f))
        assertEquals(true, peopleNotesUnderRow(1.31f))
        assertEquals(true, peopleNotesUnderRow(2.0f))
    }

    @Test fun severalExcludedCurrenciesAreAllNamed() {
        val note = missingNote(listOf("USD", "EUR"))!!
        assertTrue(note.contains(S.currencyShort("USD")))
        assertTrue(note.contains(S.currencyShort("EUR")))
    }
}
