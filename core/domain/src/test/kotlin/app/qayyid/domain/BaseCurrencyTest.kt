package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class BaseCurrencyTest {
    @Test fun defaultsToCountryCurrency() {
        assertEquals("YER", BaseCurrency.effective(null, "YER"))
        assertEquals("YER", BaseCurrency.effective("  ", "yer"))
        assertEquals("SAR", BaseCurrency.effective("sar", "YER"))
    }
    @Test fun candidatesAreUsedPlusCountry() {
        assertEquals(listOf("SAR", "USD", "YER"), BaseCurrency.candidates(listOf("usd", "SAR", "USD"), "YER"))
    }
    @Test fun validateAcceptsOnlyCandidates() {
        assertEquals("USD", BaseCurrency.validate(" usd ", listOf("USD"), "YER"))
        assertEquals("YER", BaseCurrency.validate("YER", emptyList(), "YER"))
        assertNull(BaseCurrency.validate("EUR", listOf("USD"), "YER"))
        assertNull(BaseCurrency.validate("", listOf("USD"), "YER"))
    }
    @Test fun needingRatesExcludesBase() {
        assertEquals(listOf("SAR", "USD"), BaseCurrency.needingRates("YER", listOf("YER", "USD", "SAR", "USD")))
        assertTrue(BaseCurrency.needingRates("YER", listOf("YER")).isEmpty())
    }
    @Test fun estimateShownOnlyForTwoOrMore() {
        assertFalse(BaseCurrency.showEstimate(listOf("YER", "yer")))
        assertTrue(BaseCurrency.showEstimate(listOf("YER", "USD")))
        assertFalse(BaseCurrency.showEstimate(emptyList()))
    }
    @Test fun ratesRecomputedWhenBaseChanges() {
        val rates = mapOf("USD" to 500_000_000L, "SAR" to 130_000_000L)
        assertEquals(rates, BaseCurrency.ratesAfterBaseChange("YER", "YER", rates))
        val r = BaseCurrency.ratesAfterBaseChange("YER", "USD", rates)
        assertEquals(setOf("SAR", "YER"), r.keys)
        assertEquals(260_000L, r["SAR"]) // 1 SAR = 130 YER = 0.26 USD
        assertEquals(2_000L, r["YER"])   // 1 YER = 0.002 USD
    }
    @Test fun ratesDroppedWhenNewBaseHadNoRate() {
        assertTrue(BaseCurrency.ratesAfterBaseChange("YER", "EUR", mapOf("USD" to 500_000_000L)).isEmpty())
    }
    @Test fun underivableRatesAreDropped() {
        // new base worth a tiny amount of old base: the old base would exceed the maximum rate
        val r = BaseCurrency.ratesAfterBaseChange("YER", "USD", mapOf("USD" to 1L, "SAR" to 5_000_000L))
        assertTrue("YER" !in r.keys)
    }
    @Test fun estimateNullForSingleCurrency() {
        assertNull(BaseCurrency.estimate("YER", listOf("YER" to 1000L, "USD" to 0L), emptyMap()))
    }
    @Test fun estimateConvertsAndListsMissing() {
        val e = BaseCurrency.estimate("YER", listOf("YER" to 1000L, "USD" to 200L, "SAR" to 50L), mapOf("USD" to 500_000_000L))!!
        assertEquals("YER", e.base)
        assertEquals(1000L + 200L * 500L, e.totalMinor)
        assertEquals(listOf("SAR"), e.missing)
    }
    @Test fun estimateNegativeAmountsNet() {
        val e = BaseCurrency.estimate("YER", listOf("YER" to -1000L, "USD" to 3L), mapOf("USD" to 500_000_000L))!!
        assertEquals(500L, e.totalMinor)
    }
}
