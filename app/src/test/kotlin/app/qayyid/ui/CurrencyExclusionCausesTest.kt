package app.qayyid.ui

import app.qayyid.S
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A currency left out of a converted total is named, with the reason that is actually its own - and the three reasons are three
 * different facts, not one.
 *
 * The three, and why they must not be confused:
 *
 * - no rate: the person never typed one, so the currency is not counted and he is the one who can fix it;
 * - conversion overflow: a rate exists, and this amount times that rate does not fit in the app's own number. Telling him there is no
 *   rate would send him to type one he already typed;
 * - sum overflow: every amount converted on its own and their total does not fit. Neither the rates nor the amounts are wrong, and the
 *   total is the thing that cannot be shown.
 *
 * What each case holds together, as the owner asked: the amount the card shows, the currency-specific sentence beside it, and the
 * absence of a no-rate claim when a rate exists.
 */
class CurrencyExclusionCausesTest {
    @After fun reset() = OneCurrencyView.clear()

    private val base = "YER"

    /** The note a card draws under its figure, from the same helper every converted card uses. */
    private fun note(exclusions: List<CurrencyExclusion>): String? = cardExclusionNotes(exclusions)

    @Test fun aCurrencyWithNoRateIsNamedAndSaidToBeLeftOut() {
        OneCurrencyView.base = base
        val total = totalInBase(listOf("YER" to 10_000L, "USD" to 500L), base)

        assertEquals("only the currency with a rate is counted", 10_000L, total.sumMinor)
        assertEquals("and the reason is the missing rate", listOf(ExclusionCause.NO_RATE), total.exclusions.map { it.cause })
        val n = note(total.exclusions)
        assertNotNull(n)
        assertTrue("the currency is named: " + n, n!!.contains(S.currencyShort("USD")))
        assertTrue("with the no-rate sentence: " + n, n.contains(S.excludedNoRate(S.currencyShort("USD"))))
        assertFalse("and not the too-large one", n.contains(S.excludedTooLarge(S.currencyShort("USD"))))
    }

    @Test fun aRateThatConvertsOutOfRangeIsCalledTooLargeAndNotAMissingRate() {
        OneCurrencyView.base = base
        // A rate exists - twice the base - and the amount is large enough that amount x rate does not fit in a Long.
        OneCurrencyView.putRate("USD", 2_000_000L)
        val total = totalInBase(listOf("YER" to 7L, "USD" to Long.MAX_VALUE), base)

        assertEquals("the convertible currency is counted", 7L, total.sumMinor)
        assertEquals("the reason is the conversion, not a missing rate", listOf(ExclusionCause.CONVERSION_OVERFLOW), total.exclusions.map { it.cause })
        val n = note(total.exclusions)
        assertNotNull(n)
        assertTrue("named as too large: " + n, n!!.contains(S.excludedTooLarge(S.currencyShort("USD"))))
        assertFalse("and never said to have no rate, which he would go and type again: " + n,
            n.contains(S.excludedNoRate(S.currencyShort("USD"))) || n.contains(S.noRateTail))
    }

    @Test fun amountsThatAddOutOfRangeAreCalledTooLargeAndNotAMissingRate() {
        OneCurrencyView.base = base
        OneCurrencyView.putRate("USD", 1_000_000L) // 1:1, so each amount converts exactly
        val half = Long.MAX_VALUE / 2 + 1
        val total = totalInBase(listOf("USD" to half, "USD" to half), base)

        assertEquals("the first amount converted and the second could not be added to it", half, total.sumMinor)
        assertEquals("and the reason is the sum", listOf(ExclusionCause.SUM_OVERFLOW), total.exclusions.map { it.cause })
        val n = note(total.exclusions)
        assertNotNull(n)
        assertTrue("named as too large: " + n, n!!.contains(S.excludedTooLarge(S.currencyShort("USD"))))
        assertFalse("and not as a missing rate: " + n, n.contains(S.excludedNoRate(S.currencyShort("USD"))) || n.contains(S.noRateTail))
    }

    @Test fun aTotalThatLeavesOutTwoCurrenciesForTwoReasonsNamesBothReasons() {
        OneCurrencyView.base = base
        OneCurrencyView.putRate("USD", 2_000_000L)
        val total = totalInBase(listOf("YER" to 5L, "SAR" to 300L, "USD" to Long.MAX_VALUE), base)

        assertEquals("only the base is counted", 5L, total.sumMinor)
        val causes = total.exclusions.associate { it.code to it.cause }
        assertEquals(ExclusionCause.NO_RATE, causes["SAR"])
        assertEquals(ExclusionCause.CONVERSION_OVERFLOW, causes["USD"])
        val n = note(total.exclusions)
        assertNotNull(n)
        assertTrue("the missing rate is named: " + n, n!!.contains(S.excludedNoRate(S.currencyShort("SAR"))))
        assertTrue("and the too-large one beside it: " + n, n.contains(S.excludedTooLarge(S.currencyShort("USD"))))
    }

    @Test fun aCompleteTotalCarriesNoNoteAtAll() {
        OneCurrencyView.base = base
        OneCurrencyView.putRate("USD", 1_000_000L)
        val total = totalInBase(listOf("YER" to 1_000L, "USD" to 2_000L), base)
        assertEquals(3_000L, total.sumMinor)
        assertTrue("nothing was left out", total.complete)
        assertEquals("so nothing is drawn under the figure", null, note(total.exclusions))
    }

    @Test fun theDebtTabLineCarriesTheTooLargeNoteItUsedToDrop() {
        OneCurrencyView.base = base
        OneCurrencyView.putRate("USD", 2_000_000L)
        // The shape the debts tab draws: the estimate marker, then every exclusion with its own reason, on one line.
        val total = totalInBase(listOf("YER" to 5L, "USD" to Long.MAX_VALUE), base)
        val line = notesText(estimateNotes(base, null), cardExclusionNotes(total.exclusions))
        assertNotNull(line)
        assertTrue("the estimate marker still opens the line: " + line, line!!.startsWith(S.estimateIn(S.currencyName(base))))
        assertTrue("and the excluded currency is named with its own reason: " + line,
            line.contains(S.excludedTooLarge(S.currencyShort("USD"))))
    }
}
