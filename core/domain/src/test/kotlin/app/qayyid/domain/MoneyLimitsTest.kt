package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/**
 * The arithmetic at its edges: the checked add and subtract, the numeric limits, and the one place a domain amount is
 * rounded (a conversion). Pure JVM, no Android, no UI copy.
 *
 * NOT RUN: written against 79c014d3ac68bc7a47bf4469dc92e3d8c2a581b6 and never executed here.
 */
class MoneyLimitsTest {

    // ---- the checked add: refuse, never wrap ----

    @Test fun theCheckedAddRefusesToWrapAtTheTop() {
        assertFailsWith<ArithmeticException> { Minor(Long.MAX_VALUE) + Minor(1) }
        assertFailsWith<ArithmeticException> { Minor(Long.MAX_VALUE) + Minor(Long.MAX_VALUE) }
        assertEquals(Minor(Long.MAX_VALUE), Minor(Long.MAX_VALUE - 1) + Minor(1))
    }

    @Test fun theCheckedSubtractRefusesToWrapAtTheBottom() {
        assertFailsWith<ArithmeticException> { Minor(Long.MIN_VALUE) - Minor(1) }
        assertFailsWith<ArithmeticException> { Minor(Long.MIN_VALUE) + Minor(-1) }
        assertEquals(Minor(Long.MIN_VALUE), Minor(Long.MIN_VALUE + 1) - Minor(1))
    }

    /** Long.MIN_VALUE is the value a naive negation turns back into itself: the display must not negate it whole. */
    @Test fun theDisplaySurvivesBothExtremes() {
        assertEquals("-92233720368547758.08", Minor(Long.MIN_VALUE).display(Currencies.DEFAULT_EXPONENT))
        assertEquals("92233720368547758.07", Minor(Long.MAX_VALUE).display(Currencies.DEFAULT_EXPONENT))
        assertEquals("-1", Minor(-100).display(Currencies.DEFAULT_EXPONENT))
        assertEquals("0", Minor(-0L).display(Currencies.DEFAULT_EXPONENT))
    }

    // ---- the numeric limits ----

    /**
     * Parsing and the ledger cap are two different gates and this pins both: the field accepts up to 15 whole digits
     * (a Long of minor units fits), and the ledger refuses anything above its documented 10^13 cap. A parse result above
     * the cap is not a parse bug; the write path is what says no.
     */
    @Test fun parseAcceptsUpToItsOwnBoundAndTheLedgerCapIsSeparate() {
        assertEquals(99_999_999_999_999_999L, Minor.parse("999999999999999.99", Currencies.DEFAULT_EXPONENT)!!.units)
        assertNull(Minor.parse("9".repeat(16), Currencies.DEFAULT_EXPONENT), "sixteen whole digits are refused by the parser, not truncated")
        assertEquals(Minor(Ledger.MAX_UNITS), Minor.parse("100000000000", Currencies.DEFAULT_EXPONENT)!!)
        assertEquals(Minor(Ledger.MAX_UNITS + 1), Minor.parse("100000000000.01", Currencies.DEFAULT_EXPONENT)!!)
        // the parser's largest value is about 10,000x the ledger cap: the two bounds are deliberately not the same one
        assertEquals(9_999L, 99_999_999_999_999_999L / Ledger.MAX_UNITS)
    }

    @Test fun theLedgerRefusesOneUnitAboveTheCapAndAcceptsTheCap() {
        val l = Ledger(setOf("YER"))
        val acc = AccountKey("ali", Side.RECEIVABLE, "YER")
        assertEquals(LedgerError.AmountTooLarge, (l.recordDebt(acc, Minor(Ledger.MAX_UNITS + 1), "2026-11-01") as Result.Err).error)
        assertEquals(0, l.entries.size)
        assertEquals(Ledger.MAX_UNITS, ((l.recordDebt(acc, Minor(Ledger.MAX_UNITS), "2026-11-01") as Result.Ok).value).amount.units)
        assertEquals(Ledger.MAX_UNITS, l.balance(acc))
    }

    // ---- rounding, once, inside the domain ----

    @Test fun conversionRoundsHalfAwayFromZeroOnBothSigns() {
        // 1 minor unit at half a base unit: 0.5 rounds to 1, -0.5 rounds to -1 (never toward zero)
        assertEquals(1L, FxEstimate.convertSameExponent(1, 500_000))
        assertEquals(-1L, FxEstimate.convertSameExponent(-1, 500_000))
        // just under and just over the half: the boundary is exactly at .5, not near it
        assertEquals(0L, FxEstimate.convertSameExponent(1, 499_999))
        assertEquals(1L, FxEstimate.convertSameExponent(1, 500_001))
        assertEquals(0L, FxEstimate.convertSameExponent(-1, 499_999))
        assertEquals(-1L, FxEstimate.convertSameExponent(-1, 500_001))
        // 1.5 and -1.5
        assertEquals(2L, FxEstimate.convertSameExponent(3, 500_000))
        assertEquals(-2L, FxEstimate.convertSameExponent(-3, 500_000))
    }

    /** A conversion never flips a sign and never invents one: the sign of the input decides the sign of the output. */
    @Test fun conversionKeepsTheSignOfTheAmount() {
        val rate = FxEstimate.parseRate("530.005")!!
        val positive = FxEstimate.convertSameExponent(100, rate)
        val negative = FxEstimate.convertSameExponent(-100, rate)
        assertEquals(53_001L, positive)
        assertEquals(-53_001L, negative)
        assertEquals(0L, FxEstimate.convertSameExponent(0, rate))
        // the magnitude is rounded identically on both sides, so a sum and its negative stay exact opposites
        var sum = 0L
        for (i in 1L..97L) sum += FxEstimate.convertSameExponent(i, rate)
        var negativeSum = 0L
        for (i in 1L..97L) negativeSum += FxEstimate.convertSameExponent(-i, rate)
        assertEquals(sum, -negativeSum)
    }

    /** An estimate that does not fit a Long is refused, never clamped to a made-up figure, and [FxEstimate.total] degrades. */
    @Test fun anUnrepresentableConversionIsRefusedRatherThanClamped() {
        assertFailsWith<ArithmeticException> { FxEstimate.convertSameExponent(Ledger.MAX_UNITS, FxEstimate.MAX_RATE_SCALED) }
        val r = FxEstimate.total("YER", listOf("YER" to 100L, "USD" to Ledger.MAX_UNITS), mapOf("USD" to FxEstimate.MAX_RATE_SCALED))
        assertEquals(100L, r.totalMinor)
        assertEquals(emptyList<String>(), r.missing, "an overflow is reported as too large, never as a missing rate")
        assertEquals(listOf("USD"), r.unrepresentable)
    }

    /** Rounding happens once per currency, so the printed total is the sum of the printed parts and not of the raw ones. */
    @Test fun theTotalRoundsEachCurrencyOnceNotTheSum() {
        val rate = FxEstimate.parseRate("530.005")!!
        val r = FxEstimate.total("YER", listOf("USD" to 100L, "USD" to 100L), mapOf("USD" to rate))
        assertEquals(106_002L, r.totalMinor, "two 53,000.5 rows round to 53,001 each and add to 106,002, never 106,001")
    }
}
