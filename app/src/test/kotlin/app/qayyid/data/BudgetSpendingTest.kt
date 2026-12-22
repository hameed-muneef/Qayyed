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

    private fun row(id: String, amount: Long, date: String, kind: CashKind = CashKind.EXPENSE, category: String = "طعام", currency: String = "YER", cancelled: Boolean = false, source: CashSource = CashSource.MANUAL) =
        CashItem(id, kind, source, category, currency, amount, date, cancelled = cancelled)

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
    /**
     * The income side is the spending side read the other way: the same rows, the same period, the same currency, the same cancellation
     * rule, and kind INCOME instead of EXPENSE.
     *
     * Both kinds of income the app records are here on purpose - what he typed into the till, and a customer's collection that the cashbook
     * already counts as cash - because a merchant whose till fills from customers paying debts would otherwise see an income of nothing
     * beside a cashbook showing money arriving (21 Dec 2026).
     */
    @Test fun incomeIsTheSameRowsTheOtherWay() {
        val items = listOf(
            row("typed", 400_000L, "2026-12-03", kind = CashKind.INCOME, category = "دخل"),
            row("collected", 600_000L, "2026-12-20", kind = CashKind.INCOME, category = "تحصيل عملاء", source = CashSource.AUTO_CUSTOMER),
            row("before", 900_000L, "2026-11-30", kind = CashKind.INCOME, category = "دخل"),
            row("after", 900_000L, "2027-01-01", kind = CashKind.INCOME, category = "دخل"),
            row("cancelled", 900_000L, "2026-12-06", kind = CashKind.INCOME, category = "دخل", cancelled = true),
            row("otherCurrency", 900_000L, "2026-12-06", kind = CashKind.INCOME, category = "دخل", currency = "SAR"),
            row("supplierPayment", 900_000L, "2026-12-06", kind = CashKind.EXPENSE, category = "سداد موردين", source = CashSource.AUTO_SUPPLIER),
        )
        assertEquals(1_000_000L, incomeInPeriod(items, budget.currency, budget.period, "2026-12-22"))
        // And the spending side of the same list is unmoved by the income rows above.
        assertEquals(0L, spentInCategory(items, budget.currency, budget.period, line.category))
    }

    /**
     * A row dated after today has not come in, so it is not budget income (Fateh's income sweep, 22 Dec 2026). Every other cash
     * surface caps its window at today; without the same cutoff here, a future-dated row restored from a backup counted as income
     * and could suppress the over-income warning on the card that reads it.
     */
    @Test fun aFutureDatedIncomeRowIsNotCountedAsIncome() {
        val items = listOf(
            row("cameIn", 500_000L, "2026-12-10", kind = CashKind.INCOME, category = "دخل"),
            row("nextMonth", 900_000L, "2027-01-05", kind = CashKind.INCOME, category = "دخل"),
            row("sameMonthLater", 700_000L, "2026-12-28", kind = CashKind.INCOME, category = "دخل"),
        )
        val january = Budgets.Period("2027-01-01", "2027-01-31")
        // The row inside the period but after today is not counted; the one that already came in is.
        assertEquals(0L, incomeInPeriod(items, "YER", january, "2026-12-22"))
        // The same period read on a day it has reached counts it.
        assertEquals(900_000L, incomeInPeriod(items, "YER", january, "2027-01-10"))
        // Inside the live month, a row dated later this month is not income yet, and the one that came in still is.
        assertEquals(500_000L, incomeInPeriod(items, "YER", budget.period, "2026-12-22"))
        assertEquals(1_200_000L, incomeInPeriod(items, "YER", budget.period, "2026-12-31"))
    }

    /**
     * His own example, with the arithmetic computed rather than typed: an income of ten thousand against four planned items of one thousand.
     * Planned is the sum of the lines, and what is left is income minus planned - 4,000 and 6,000 here, in a currency of two decimals.
     */
    @Test fun aPlanOfFourLinesAgainstTenThousandLeavesSix() {
        val items = listOf(row("income", 1_000_000L, "2026-12-02", kind = CashKind.INCOME, category = "دخل"))
        val income = incomeInPeriod(items, budget.currency, budget.period, "2026-12-22")
        val plannedLines = listOf(100_000L, 100_000L, 100_000L, 100_000L)
        val planned = plannedLines.sumOf { it }
        assertEquals(400_000L, planned)
        assertEquals(600_000L, income - planned)
        // And a plan above the income is the same two numbers with a negative remainder, which is what the card's warning reads.
        val overPlanned = planned + 1_000_000L
        assert(overPlanned > income)
    }

}
