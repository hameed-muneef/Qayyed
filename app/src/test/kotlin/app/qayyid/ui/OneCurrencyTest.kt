package app.qayyid.ui

import app.qayyid.data.CashItem
import app.qayyid.data.CashKind
import app.qayyid.data.CashSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one-currency view is a display conversion: rates come from the snapshot, and a currency without a rate is named and left out
 * of the total - never counted as zero, and never silently dropped.
 */
class OneCurrencyTest {
    @After fun reset() = OneCurrencyView.clear()

    private fun typed(vararg pairs: Pair<String, Long>) { pairs.forEach { (c, v) -> OneCurrencyView.putRate(c, v) } }

    private fun item(id: String, cur: String, minor: Long) =
        CashItem(id, CashKind.EXPENSE, CashSource.MANUAL, "cat", cur, minor, "2026-01-01")

    @Test fun addsCurrenciesUpWithTheRatesTypedThisSession() {
        typed("USD" to 500_000L)
        val (total, missing) = totalInBase(listOf("YER" to 10_000L, "USD" to 200L), "YER")
        assertEquals(10_100L, total)
        assertTrue(missing.isEmpty())
    }

    @Test fun aCurrencyWithNoRateIsNamedAndNeverCountedAsZero() {
        typed("USD" to 500_000L)
        val (total, missing) = totalInBase(listOf("YER" to 10_000L, "EUR" to 7_500L), "YER")
        assertEquals(10_000L, total)
        assertEquals(listOf("EUR"), missing)
        assertNull(inBase(7_500L, "EUR", "YER"))
    }

    @Test fun aStoredRateIsNeverUsed() {
        // The book holds a rate for USD; the view must still ask, and count USD as unconverted until a rate is typed here.
        assertNull(inBase(200L, "USD", "YER"))
        val (total, missing) = totalInBase(listOf("USD" to 200L), "YER")
        assertEquals(0L, total)
        assertEquals(listOf("USD"), missing)
    }

    @Test fun aZeroBalanceIsNotReportedAsUnconverted() {
        val (total, missing) = totalInBase(listOf("YER" to 0L, "EUR" to 0L), "YER")
        assertEquals(0L, total)
        assertTrue(missing.isEmpty())
    }

    @Test fun theBaseItselfIsNeverConverted() {
        assertEquals(4_200L, inBase(4_200L, "YER", "YER"))
    }

    /**
     * A row whose currency has no rate typed yet stays in the list, in its own currency and its own figure, and is named.
     *
     * Dropping it was a real defect: the person turns the view on, picks YER, has not typed a SAR rate, and his SAR rows
     * vanish from his own cashbook. Only the money totals leave such a row out; the list never does.
     */
    @Test fun aRowWithNoRateStaysInTheListInItsOwnCurrency() {
        typed("USD" to 2_000_000L)
        val stored = listOf(item("a", "YER", 1_000L), item("b", "USD", 500L), item("c", "EUR", 900L))
        val (rows, missing) = rowsInBase(stored, "YER")
        assertEquals("every row is still in the list", 3, rows.size)
        assertEquals(listOf("a", "b", "c"), rows.map { it.id })
        assertEquals(listOf("YER", "YER", "EUR"), rows.map { it.currency })
        assertEquals(listOf(1_000L, 1_000L, 900L), rows.map { it.amountMinor })
        assertEquals("the currency with no rate is named", listOf("EUR"), missing)
        assertEquals("and the stored rows are not touched", listOf("YER", "USD", "EUR"), stored.map { it.currency })
        assertEquals(listOf(1_000L, 500L, 900L), stored.map { it.amountMinor })
    }

    @Test fun theViewStartsOffAndIsCleared() {
        assertNull(OneCurrencyView.base)
        OneCurrencyView.base = "USD"
        typed("YER" to 1L)
        assertEquals(mapOf("YER" to 1L), OneCurrencyView.rates)
        OneCurrencyView.removeRate("YER")
        assertTrue(OneCurrencyView.rates.isEmpty())
        typed("YER" to 1L)
        OneCurrencyView.clear()
        assertNull(OneCurrencyView.base)
        assertTrue(OneCurrencyView.rates.isEmpty())
    }

    @Test fun cancellingKeepsTheRatesWhileTheModeIsOn() {
        OneCurrencyView.base = "YER"
        typed("USD" to 500_000L)
        OneCurrencyView.cancel()
        assertEquals("YER", OneCurrencyView.base)
        assertEquals(mapOf("USD" to 500_000L), OneCurrencyView.rates)
    }

    @Test fun cancellingWithNothingConfirmedWipesWhatWasTyped() {
        typed("USD" to 500_000L)
        OneCurrencyView.cancel()
        assertNull(OneCurrencyView.base)
        assertTrue(OneCurrencyView.rates.isEmpty())
    }
}
