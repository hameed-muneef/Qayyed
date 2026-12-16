package app.qayyid.data

import app.qayyid.domain.Budgets
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What a budget counts, at the layer where the shop book and the personal book meet: the same rules, one filter, and only the rows of the
 * book the budget belongs to.
 */
class BudgetSpendingTest {
    private val december = Budgets.Period("2026-12-01", "2026-12-31")
    private val budget = Budgets.Budget("b1", "shop", "YER", december, listOf(Budgets.Line("طعام", 100000L, "")))
    private val line = budget.lines.first()

    private fun row(id: String, amount: Long, date: String, kind: CashKind = CashKind.EXPENSE, category: String = "طعام", currency: String = "YER", cancelled: Boolean = false) =
        CashItem(id, kind, CashSource.MANUAL, category, currency, amount, date, cancelled = cancelled)

    @Test fun theFirstAndLastDayOfThePeriodCountAndTheNeighboursDoNot() {
        val items = listOf(row("a", 1000L, "2026-11-30"), row("b", 2000L, "2026-12-01"), row("c", 3000L, "2026-12-31"), row("d", 4000L, "2027-01-01"))
        assertEquals(5000L, spentInCategory(items, budget.currency, budget.period, line.category))
        assertEquals(listOf("b", "c"), itemsInCategory(items, budget.currency, budget.period, line.category).map { it.id })
    }

    @Test fun incomeCancelledRowsAndOtherCurrenciesCountNothing() {
        val items = listOf(
            row("income", 9000L, "2026-12-05", kind = CashKind.INCOME),
            row("cancelled", 9000L, "2026-12-05", cancelled = true),
            row("sar", 9000L, "2026-12-05", currency = "SAR"),
            row("food", 1500L, "2026-12-05"),
        )
        assertEquals(1500L, spentInCategory(items, budget.currency, budget.period, line.category))
    }

    @Test fun aCategoryThatOnlyTheOtherBookUsesCountsNothing() {
        // The shop's rows, handed to the shop's budget: the personal book's food line is not among them at all.
        val shopRows = listOf(row("s1", 7000L, "2026-12-04", category = "بضاعة"), row("s2", 3000L, "2026-12-04", category = "إيجار"))
        val personalBudget = Budgets.Budget("p1", "home", "YER", december, listOf(Budgets.Line("طعام", 50000L, "حامد")))
        assertEquals(0L, spentInCategory(shopRows, personalBudget.currency, personalBudget.period, personalBudget.lines.first().category))
        // And the shop's own line over its own rows counts them.
        val shopBudget = Budgets.Budget("b2", "shop", "YER", december, listOf(Budgets.Line("بضاعة", 20000L, "")))
        assertEquals(7000L, spentInCategory(shopRows, shopBudget.currency, shopBudget.period, shopBudget.lines.first().category))
    }

    @Test fun theFigureIsTheSumOfTheRowsItOpens() {
        val items = listOf(row("a", 1200L, "2026-12-02"), row("b", 800L, "2026-12-20"), row("c", 5000L, "2026-12-21", category = "إيجار"))
        val rows = itemsInCategory(items, budget.currency, budget.period, line.category)
        assertEquals(spentInCategory(items, budget.currency, budget.period, line.category), rows.sumOf { it.amountMinor })
        assertEquals(2000L, spentInCategory(items, budget.currency, budget.period, line.category))
    }
}
