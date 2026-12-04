package app.qayyid.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileCardBalanceTest {
    // AED sorts before SAR. AED has entries that net to zero, so it is in the list; SAR 300 is open.
    @Test fun aZeroCurrencyAheadOfARealBalanceDoesNotMuteTheCard() {
        val s = balanceCardState(listOf("AED" to 0L, "SAR" to 30000L))
        assertFalse("the card must keep the accent colour while SAR 300 is owed", s.nothingOwed)
        assertEquals("SAR" to 30000L, s.primary)
    }

    @Test fun everyCurrencyAtZeroMutesTheCardAndShowsZero() {
        val s = balanceCardState(listOf("AED" to 0L, "SAR" to 0L))
        assertTrue(s.nothingOwed)
        assertEquals("AED" to 0L, s.primary)
    }

    @Test fun noCurrenciesIsNothingOwed() {
        val s = balanceCardState(emptyList())
        assertTrue(s.nothingOwed)
        assertEquals(null, s.primary)
    }

    @Test fun aSingleRealBalanceKeepsTheAccent() {
        assertFalse(balanceCardState(listOf("YER" to -500L)).nothingOwed)
    }

    // Two real balances: the collapsed card names the larger amount, not the one whose code sorts first, and the word
    // beside it carries the direction. Equal magnitudes keep the earlier currency, which is the shop's order.
    @Test fun theCollapsedCardNamesTheLargestAmountAndATieKeepsTheEarlierCurrency() {
        val s = balanceCardState(listOf("AED" to 30000L, "SAR" to -50000L))
        assertFalse("a credit still keeps the accent, as before", s.nothingOwed)
        assertEquals("the SAR credit is the larger amount, so the card names SAR", "SAR" to -50000L, s.primary)
        assertEquals("equal magnitudes keep the earlier currency", "AED" to 30000L,
            balanceCardState(listOf("AED" to 30000L, "SAR" to -30000L)).primary)
    }
}
