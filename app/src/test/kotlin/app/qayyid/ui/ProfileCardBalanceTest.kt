package app.qayyid.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The collapsed balance card's state.
 *
 * The two cases that used to assert a ranking are gone with the ranking itself: the card no longer names the largest raw figure,
 * because raw minor units of two currencies are not comparable and the header above them took its direction from that choice.
 * Fateh's review, 12 Dec 2026: two balances are not a ranking.
 */
class ProfileCardBalanceTest {
    // AED sorts before SAR. AED has entries that net to zero, so it is in the list; SAR 300 is open.
    @Test fun aZeroCurrencyAheadOfARealBalanceDoesNotMuteTheCard() {
        val s = balanceCardState(listOf("AED" to 0L, "SAR" to 30000L))
        assertFalse("the card must keep the accent colour while SAR 300 is owed", s.nothingOwed)
        assertEquals("only the currency that carries a balance is a row", listOf("SAR" to 30000L), s.rows)
        assertEquals("one balance is the only case with a single figure", "SAR" to 30000L, s.single)
        assertEquals(1, s.count)
    }

    @Test fun everyCurrencyAtZeroMutesTheCardAndShowsNoRows() {
        val s = balanceCardState(listOf("AED" to 0L, "SAR" to 0L))
        assertTrue(s.nothingOwed)
        assertTrue(s.rows.isEmpty())
        assertNull(s.single)
    }

    @Test fun noCurrenciesIsNothingOwed() {
        val s = balanceCardState(emptyList())
        assertTrue(s.nothingOwed)
        assertNull(s.single)
        assertEquals(0, s.count)
    }

    @Test fun aSingleRealBalanceKeepsTheAccent() {
        assertFalse(balanceCardState(listOf("YER" to -500L)).nothingOwed)
    }

    // Two real balances in different directions: both are rows, in the order the book gave them, and neither stands for the other.
    // The old state named the larger by magnitude ("SAR" -50000 here) and the header read its direction off that.
    @Test fun twoBalancesAreBothRowsAndNeitherIsChosen() {
        val s = balanceCardState(listOf("AED" to 30000L, "SAR" to -50000L))
        assertFalse("a credit still keeps the accent, as before", s.nothingOwed)
        assertEquals("both balances, in the book's own order", listOf("AED" to 30000L, "SAR" to -50000L), s.rows)
        assertNull("no currency is chosen to stand for the person", s.single)
        assertEquals(2, s.count)
    }

    // Equal magnitudes used to fall back to the earlier currency; with no ranking there is nothing to break the tie.
    @Test fun equalMagnitudesAreStillTwoRows() {
        val s = balanceCardState(listOf("AED" to 30000L, "SAR" to -30000L))
        assertEquals(listOf("AED" to 30000L, "SAR" to -30000L), s.rows)
        assertNull(s.single)
    }
}
