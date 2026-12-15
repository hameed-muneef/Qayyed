package app.qayyid.ui

import app.qayyid.data.CashItem
import app.qayyid.data.CashKind
import app.qayyid.data.CashSource
import app.qayyid.data.CashbookAggregator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The cashbook card's total in the one-currency view is the conversion of the per-currency sums, decided by the owner (Hameed,
 * 14 Dec 2026, «تمام مع الاجمالي»), not the sum of the rows each converted on its own.
 *
 * These cases pin what that means and, just as importantly, what it does not: the card and the rows can disagree, and the gap is
 * bounded by the number of rows in the currency, not by one minor unit per currency. A test asserting "at most one minor unit per
 * currency" would be asserting something false about half-up rounding, so it is not here.
 */
class CashbookCardTotalTest {
    @After fun reset() = OneCurrencyView.clear()

    private fun typed(vararg pairs: Pair<String, Long>) { pairs.forEach { (c, v) -> OneCurrencyView.putRate(c, v) } }

    private fun row(id: String, kind: CashKind, cur: String, minor: Long) =
        CashItem(id, kind, CashSource.MANUAL, "cat", cur, minor, "2026-01-01")

    /** The card's figures exactly as the screen composes them: one summary per currency, converted once, then added. */
    private fun card(rows: List<CashItem>, base: String) =
        cashTotalsInBase(
            listOf("USD", "EUR").map { c -> c to CashbookAggregator.summarize(rows, c, "2026-01-01", "2026-12-31") },
            base,
        )

    @Test fun theCardTotalIsTheConversionOfTheSums() {
        typed("EUR" to 333_333L) // one EUR cent is a third of a USD cent, so every conversion rounds
        val rows = listOf(row("e1", CashKind.EXPENSE, "EUR", 100L), row("e2", CashKind.EXPENSE, "EUR", 100L))
        val totals = card(rows, "USD")
        val expected = totalInBase(listOf("USD" to 0L, "EUR" to 200L), "USD")
        assertEquals("the card is the converted sum of the rows in that currency", expected.sumMinor, totals.expenseMinor)
        assertEquals("two cents at a third each round to sixty-seven", 67L, totals.expenseMinor)
    }

    @Test fun theGapAgainstTheRowsGrowsWithTheRowCountAndIsNotOnePerCurrency() {
        typed("EUR" to 333_333L)
        val rows = (1..7).map { row("e$it", CashKind.EXPENSE, "EUR", 1L) }
        val totals = card(rows, "USD")
        // Each row on its own: 0.333333 of a USD cent, which rounds to nothing. Seven of them add to nothing.
        val rowsEachConverted = rows.sumOf { inBase(it.amountMinor, it.currency, "USD") ?: 0L }
        assertEquals("seven one-cent rows, each converted, add to zero", 0L, rowsEachConverted)
        // The same seven cents converted once: 2.333331, which rounds to 2.
        assertEquals("their sum converted once is two", 2L, totals.expenseMinor)
        val gap = totals.expenseMinor - rowsEachConverted
        assertEquals(2L, gap)
        assertTrue("the gap can exceed one minor unit, so no case may pin it at one", gap > 1L)
    }

    @Test fun incomeAndExpenseAreConvertedSeparatelyAndTheNetFollowsThem() {
        typed("EUR" to 500_000L) // exactly half: no rounding anywhere, so the arithmetic is visible
        val rows = listOf(
            row("i1", CashKind.INCOME, "EUR", 300L),
            row("e1", CashKind.EXPENSE, "USD", 100L),
        )
        val totals = card(rows, "USD")
        assertEquals(150L, totals.incomeMinor)
        assertEquals(100L, totals.expenseMinor)
        assertEquals(50L, totals.netMinor)
        assertTrue(totals.complete)
    }

    @Test fun aCurrencyWithNoRateIsLeftOutAndNamed() {
        val rows = listOf(row("e1", CashKind.EXPENSE, "EUR", 500L), row("e2", CashKind.EXPENSE, "USD", 100L))
        val totals = card(rows, "USD")
        assertEquals("the converted currency still counts", 100L, totals.expenseMinor)
        assertEquals(listOf("EUR"), totals.missing)
        assertFalse("a missing rate is not a figure that stands for the whole", totals.complete)
        assertTrue("nothing here was too large to represent", totals.unrepresentable.isEmpty())
    }
}
