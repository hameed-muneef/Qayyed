package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class BaseCurrencyTest {
    @Test
    fun anEstimateThatCannotRepresentACurrencySaysSoInsteadOfDroppingIt() {
        // The total is right and the currency is left out, but the REASON used to be dropped before any surface could say it. A currency with
        // a rate that cannot be represented is not a currency with no rate, and the model now keeps the two apart.
        val cap = Ledger.MAX_UNITS
        val e = BaseCurrency.estimate("YER", listOf("YER" to 100L, "USD" to cap), mapOf("USD" to FxEstimate.MAX_RATE_SCALED))!!
        assertEquals(100L, e.totalMinor)
        assertEquals(emptyList<String>(), e.missing, "the rate exists, so this is not a missing rate")
        assertEquals(listOf("USD"), e.unrepresentable)
    }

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
        // 1 USD = 1,000,000 YER, 1 EUR = 0.000001 YER: EUR derives to 1e-12 USD, rounds to 0 and is dropped; YER = 0.000001 USD stays.
        val z = BaseCurrency.ratesAfterBaseChange("YER", "USD", mapOf("USD" to 1_000_000L * 1_000_000L, "EUR" to 1L))
        assertNull(z["EUR"]); assertEquals(1L, z["YER"])
        // 1 USD = 0.000001 YER: the old base derives to 1e12 and stays; a rate that derives above the ceiling is dropped.
        // The ceiling is 10^9 base per foreign unit, so the dropped one has to be above that, not merely above 10^6.
        val big = BaseCurrency.ratesAfterBaseChange("YER", "USD", mapOf("USD" to 1L, "SAR" to FxEstimate.MAX_RATE_SCALED + 1L))
        assertNull(big["SAR"]); assertEquals(1_000_000_000_000L, big["YER"])
    }
    @Test fun derivedRateRoundsHalfAway() {
        val r = BaseCurrency.ratesAfterBaseChange("YER", "USD", mapOf("USD" to 3_000_000L, "SAR" to 1_000_000L))
        assertEquals(333_333L, r["SAR"]); assertEquals(333_333L, r["YER"])
    }
    @Test fun estimateAgreesAfterBaseChange() {
        val old = mapOf("USD" to 500_000_000L, "SAR" to 125_000_000L)
        val amounts = listOf("YER" to 1000L, "USD" to 2L, "SAR" to 8L)
        val a = BaseCurrency.estimate("YER", amounts, old)!!.totalMinor
        val b = BaseCurrency.estimate("USD", amounts, BaseCurrency.ratesAfterBaseChange("YER", "USD", old))!!.totalMinor
        assertEquals(a, b * 500)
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
