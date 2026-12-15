package app.qayyid.ui

import app.qayyid.S
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the Home net card says under its figure, composed the way Screens.kt:591 composes it.
 *
 * The card converts through totalInBase, which keeps the two reasons a currency is not in the total apart: no rate typed, and a rate whose
 * conversion cannot be represented. Both have to reach the note, because a figure that quietly leaves out a whole currency is the one thing a
 * merchant cannot check for himself.
 */
class HomeEstimateNoteTest {
    @Test
    fun aCurrencyThatCannotBeRepresentedIsNamedUnderTheFigure() {
        val note = notesText(estimateNotes("YER", emptyList()), tooLargeNote(listOf("USD")))
        assertNotNull("the card says something", note)
        assertTrue("it names the too-large currency", note!!.contains(S.errTooBig))
        // The too-large line names the currency by design (OneCurrency.kt:118), so the currency's name cannot be what tells the two
        // notes apart: the missing-rate wording is.
        assertFalse("and it does not claim a missing rate", note.contains(S.noRateFor(S.currencyShort("USD"))))
    }

    @Test
    fun aCurrencyWithNoRateKeepsItsOwnLine() {
        val note = notesText(estimateNotes("YER", listOf("USD")), tooLargeNote(emptyList()))
        assertNotNull(note)
        assertTrue("the missing rate is named", note!!.contains(S.currencyShort("USD")))
    }

    @Test
    fun bothReasonsAreShownWhenBothAreThere() {
        val note = notesText(estimateNotes("YER", listOf("USD")), tooLargeNote(listOf("SAR")))!!
        assertTrue("no rate", note.contains(S.currencyShort("USD")))
        assertTrue("too large", note.contains(S.errTooBig))
    }

    @Test
    fun nothingToSayMeansNoNoteAtAll() {
        // Nothing to say is the one-currency view being off, which is a null base: with a base the card always says the figure is an
        // estimate in it (OneCurrency.kt:135-149), and that line is the reason the note exists at all.
        assertNull(notesText(estimateNotes(null, emptyList()), tooLargeNote(emptyList())))
    }
}
