package app.qayyid.ui

import app.qayyid.data.CashItem
import app.qayyid.data.CashKind
import app.qayyid.data.CashSource
import app.qayyid.data.spentInCategory
import app.qayyid.domain.Budgets
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What counts against a budget line. Each case is a way the figure could lie: another currency, another category, a row outside the
 * period, a cancelled row, or income counted as spending.
 */
class BudgetSpentTest {
    private val december = Budgets.monthOf("2026-12-15")

    private fun item(category: String, minor: Long, date: String = "2026-12-10", currency: String = "YER",
                     kind: CashKind = CashKind.EXPENSE, cancelled: Boolean = false) =
        CashItem("i$minor$category$date", kind, CashSource.MANUAL, category, currency, minor, date, cancelled = cancelled)

    @Test fun onlyTheSameCategoryInTheSameCurrencyInsideThePeriodCounts() {
        val items = listOf(
            item("طعام", 50_000),
            item("طعام", 20_000, date = "2026-12-31"),
            item("طعام", 99_000, date = "2027-01-01"),      // next month
            item("طعام", 99_000, date = "2026-11-30"),      // last month
            item("طعام", 99_000, currency = "USD"),         // another currency, never converted
            item("مواصلات", 99_000),                        // another line
        )
        assertEquals(70_000L, spentInCategory(items, "YER", december, "طعام"))
    }

    @Test fun aCancelledRowCountsNothing() {
        val items = listOf(item("طعام", 50_000), item("طعام", 30_000, cancelled = true))
        assertEquals(50_000L, spentInCategory(items, "YER", december, "طعام"))
    }

    @Test fun incomeInTheSameCategoryIsNotSpending() {
        val items = listOf(item("طعام", 50_000), item("طعام", 70_000, kind = CashKind.INCOME))
        assertEquals(50_000L, spentInCategory(items, "YER", december, "طعام"))
    }

    @Test fun aCategoryWithNothingSpentReadsZero() {
        assertEquals(0L, spentInCategory(emptyList(), "YER", december, "طعام"))
    }
}
