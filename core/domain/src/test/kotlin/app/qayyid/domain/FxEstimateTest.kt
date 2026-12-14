package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FxEstimateTest {
    /**
     * A merchant on an Arabic keyboard types Arabic-Indic digits. The cash amount field always mapped them; the rate field
     * did not, so the same digits were refused two rows above the field that accepted them.
     */
    @Test fun arabicIndicAndPersianDigitsAreRatesToo() {
        assertEquals(530_000_000L, FxEstimate.parseRate("\u0665\u0663\u0660"))          // ٥٣٠
        assertEquals(530_000_000L, FxEstimate.parseRate("\u06F5\u06F3\u06F0"))          // ۵۳۰
        assertEquals(530_500_000L, FxEstimate.parseRate("\u0665\u0663\u0660\u066B\u0665")) // ٥٣٠٫٥
        assertEquals(530_000_000L, FxEstimate.parseRate("  \u0665\u0663\u0660  "))       // padded
    }

    @Test fun ownerExample110000() {
        val rate = FxEstimate.parseRate("500")!!
        val r = FxEstimate.total("YER", listOf("YER" to 1_000_000L, "USD" to 20_000L), mapOf("USD" to rate))
        assertEquals(11_000_000L, r.totalMinor) // 110,000.00
        assertEquals(emptyList(), r.missing)
    }
    @Test fun parseRate() {
        assertEquals(500_000_000L, FxEstimate.parseRate("500"))
        assertEquals(100L, FxEstimate.parseRate("0.0001"))
        assertEquals(3_750_000L, FxEstimate.parseRate(" 3.75 "))
        assertNull(FxEstimate.parseRate("0")); assertNull(FxEstimate.parseRate("-1")); assertNull(FxEstimate.parseRate("1.0000001"))
        assertNull(FxEstimate.parseRate("abc")); assertNull(FxEstimate.parseRate(""))
    }
    @Test fun roundsHalfAwayFromZero() {
        // 1 minor unit at 0.5 -> 0.5 -> rounds to 1; -1 -> -1; 1 at 0.4 -> 0
        assertEquals(1L, FxEstimate.convertSameExponent(1, 500_000))
        assertEquals(-1L, FxEstimate.convertSameExponent(-1, 500_000))
        assertEquals(0L, FxEstimate.convertSameExponent(1, 400_000))
        assertEquals(2L, FxEstimate.convertSameExponent(3, 500_000)) // 1.5 -> 2
        assertEquals(-2L, FxEstimate.convertSameExponent(-3, 500_000))
    }
    @Test fun missingRateIsLeftOutAndReported() {
        val r = FxEstimate.total("YER", listOf("YER" to 100L, "USD" to 5L, "SAR" to 0L), emptyMap())
        assertEquals(100L, r.totalMinor); assertEquals(listOf("USD"), r.missing)
    }
    @Test fun roundsOncePerCurrency() {
        // two currencies each 0.5 rounded up separately = 2, not rounding the sum
        val r = FxEstimate.total("X", listOf("A" to 1L, "B" to 1L), mapOf("A" to 500_000L, "B" to 500_000L))
        assertEquals(2L, r.totalMinor)
    }
    @Test fun negativeNetConverts() {
        assertEquals(-5_000_000L, FxEstimate.convertSameExponent(-10_000, 500_000_000))
    }
    @Test fun unrepresentableEstimateDegradesToUnavailableInsteadOfCrashing() {
        // A cap-sized amount at the highest accepted rate does not fit in a Long. The estimate must
        // degrade to the same unavailable state a missing rate produces, not throw out of composition.
        val cap = Ledger.MAX_UNITS
        assertFailsWith<ArithmeticException> { FxEstimate.convertSameExponent(cap, FxEstimate.MAX_RATE_SCALED) }
        val r = FxEstimate.total("YER", listOf("YER" to 100L, "USD" to cap), mapOf("USD" to FxEstimate.MAX_RATE_SCALED))
        assertEquals(100L, r.totalMinor)
        assertEquals(emptyList<String>(), r.missing, "too large is not a missing rate")
        assertEquals(listOf("USD"), r.unrepresentable)
    }

    @Test fun aGroupingSeparatorInARateIsRefusedNotTranslated() {
        // "500,000" was translated to "500.000" by the rate field and saved as rate 500, making every equivalent wrong by 1000x with a
        // stored rate that looked valid. The field no longer translates it, and the parser refuses it outright.
        assertTrue(FxEstimate.parseRateChecked("500,000") is FxEstimate.Parsed.Invalid)
        assertEquals(500_000_000L, FxEstimate.parseRate("500.0")) // and a plain decimal still parses
    }
}
