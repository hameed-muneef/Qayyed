package app.qayyid.ui

import app.qayyid.data.DisplayRates
import app.qayyid.data.SessionRates
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Display and export read only the rates typed in this session. [DisplayRates] no longer accepts a rate at all - the book's own
 * currency is all it is told - so a saved rate has no path to a number on screen or in a statement.
 */
class StoredRateCannotReachTheScreenTest {
    @After fun reset() { SessionRates.clear(); DisplayRates.set("") }

    @Test fun withoutASessionRateNothingIsConverted() {
        DisplayRates.set("YER")
        assertTrue("the display wrapper still holds rates", DisplayRates.rates.isEmpty())
        assertNull(DisplayRates.equivalentMinor(100_000L, "USD"))
        assertFalse(formatMoneyEquivalent(100_000L, "USD").contains("≈"))
        assertNull(inBase(100_000L, "USD", "YER"))
        val t = totalInBase(listOf("USD" to 100_000L), "YER")
        assertEquals(0L, t.sumMinor)
        assertEquals(listOf("USD"), t.missing)
    }

    @Test fun theTypedRateIsTheOnlyOneThatConverts() {
        DisplayRates.set("YER")
        SessionRates.putRate("USD", 530_000_000L)
        assertEquals(53_000_000L, DisplayRates.equivalentMinor(100_000L, "USD"))
        assertTrue(formatMoneyEquivalent(100_000L, "USD").contains("≈"))
        assertEquals(53_000_000L, inBase(100_000L, "USD", "YER"))
        SessionRates.clear()
        assertNull(DisplayRates.equivalentMinor(100_000L, "USD"))
    }

    @Test fun theSessionBaseIsWhatTheScreenConvertsInto() {
        DisplayRates.set("YER")
        SessionRates.base = "SAR"
        SessionRates.putRate("USD", 1_887_000_000L)
        assertEquals("SAR", DisplayRates.base)
        assertEquals(188_700_000L, DisplayRates.equivalentMinor(100_000L, "USD"))
    }
}
