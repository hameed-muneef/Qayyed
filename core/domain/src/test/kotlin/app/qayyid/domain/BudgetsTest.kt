package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * A budget against the cashbook. Each case is a fact he will read on the screen and act on: which line is over, and whether he is
 * spending faster than the month is passing.
 */
class BudgetsTest {
    private fun budget(vararg lines: Budgets.Line, period: Budgets.Period = Budgets.monthOf("2026-12-15"), currency: String = "YER") =
        Budgets.Budget("b1", "المدرسة", currency, period, lines.toList())

    private fun line(category: String, budgeted: Long, who: String = "أمينة") = Budgets.Line(category, budgeted, who)

    @Test fun aMonthIsTheFirstToTheLastDayOfItsOwnLength() {
        assertEquals(Budgets.Period("2026-02-01", "2026-02-28"), Budgets.monthOf("2026-02-10"))
        assertEquals(Budgets.Period("2026-12-01", "2026-12-31"), Budgets.monthOf("2026-12-15"))
        assertEquals(31, Budgets.daysIn(Budgets.monthOf("2026-12-15")))
        assertEquals(28, Budgets.daysIn(Budgets.monthOf("2026-02-10")))
    }

    @Test fun howFarThroughThePeriodIsMeasuredInThousandthsAndTheDayCounts() {
        val december = Budgets.monthOf("2026-12-15")
        assertEquals(0, Budgets.elapsedPermille(december, "2026-11-30"), "before it starts is nothing")
        // The first day of 31: one day is already spent.
        assertEquals(32, Budgets.elapsedPermille(december, "2026-12-01"))
        assertEquals(1000, Budgets.elapsedPermille(december, "2026-12-31"), "the last day is the whole period")
        assertEquals(1000, Budgets.elapsedPermille(december, "2027-01-05"), "and so is anything after it")
    }

    @Test fun spentIsComparedLineByLineAndTheTotalsAreTheSumOfTheLines() {
        val b = budget(line("طعام", 100_000), line("مواصلات", 50_000))
        val spent = mapOf("طعام" to 60_000L, "مواصلات" to 20_000L)
        val p = Budgets.progress(b, "2026-12-15") { spent[it] ?: 0L }
        assertEquals(150_000L, p.budgetedMinor)
        assertEquals(80_000L, p.spentMinor)
        assertEquals(70_000L, p.remainingMinor)
        assertEquals(40_000L, p.lines[0].remainingMinor)
        assertTrue(!p.over)
    }

    @Test fun aLineOverItsBudgetShowsAMinusAndMakesTheWholeBudgetOver() {
        val b = budget(line("طعام", 100_000), line("مواصلات", 50_000))
        val spent = mapOf("طعام" to 130_000L, "مواصلات" to 10_000L)
        val p = Budgets.progress(b, "2026-12-15") { spent[it] ?: 0L }
        assertEquals(-30_000L, p.lines[0].remainingMinor)
        assertTrue(p.lines[0].over)
        // The total is 140,000 against 150,000: the budget as a whole is not over, and it must not say it is - but 93% spent by
        // mid-month is ahead of the calendar, which is a different fact and both are shown.
        assertEquals(10_000L, p.remainingMinor)
        assertEquals(Budgets.State.AHEAD, p.state)
    }

    @Test fun spendingFasterThanTheMonthIsPassingIsSaidSo() {
        val b = budget(line("طعام", 100_000))
        // 80% spent on the second day of the month.
        val p = Budgets.progress(b, "2026-12-02") { 80_000L }
        assertEquals(Budgets.State.AHEAD, p.state)
        // The same 80% on the 28th is on pace.
        val late = Budgets.progress(b, "2026-12-28") { 80_000L }
        assertEquals(Budgets.State.ON_PACE, late.state)
    }

    @Test fun overIsAFactAboutMoneyAndWinsOverTheCalendar() {
        val b = budget(line("طعام", 100_000))
        val p = Budgets.progress(b, "2026-12-31") { 120_000L }
        assertEquals(Budgets.State.OVER, p.state)
        assertEquals(-20_000L, p.remainingMinor)
    }

    @Test fun nothingSpentYetIsNotTheSameAsOnPace() {
        val b = budget(line("طعام", 100_000))
        assertEquals(Budgets.State.NOT_STARTED, Budgets.progress(b, "2026-12-15") { 0L }.state)
    }

    @Test fun aLineWithNoBudgetButSpendingIsOverRatherThanADivisionByZero() {
        val b = budget(line("طعام", 0))
        val p = Budgets.progress(b, "2026-12-15") { 5_000L }
        assertEquals(1000, p.spentPermille)
        assertEquals(Budgets.State.OVER, p.state)
    }

    @Test fun aCategoryWithNoSpendingReadsZeroRatherThanBeingMissing() {
        val b = budget(line("طعام", 100_000), line("ملابس", 40_000))
        val p = Budgets.progress(b, "2026-12-15") { 0L }
        assertEquals(2, p.lines.size)
        assertEquals(0L, p.lines[1].spentMinor)
        assertEquals(140_000L, p.remainingMinor)
    }

    @Test fun aPeriodThatEndsBeforeItStartsIsRefusedRatherThanSilentlyEmpty() {
        assertFailsWith<IllegalArgumentException> { Budgets.Period("2026-12-31", "2026-12-01") }
        assertFailsWith<IllegalArgumentException> { Budgets.Period("2026-12-01", "2026-13-01") }
    }

    @Test fun twoLinesOnOneCategoryAreOneLineOnTheCardSoTheSpendIsCountedOnce() {
        // A file from before the dialog refused a second line on one category: two lines of 10,000 on «بقالة», and 5,000 actually
        // spent in it. The category's spend is one fact, so it is told once: 20,000 budgeted, 5,000 spent, 15,000 left. Summing two
        // lines that were each handed the whole 5,000 said 10,000 spent and 10,000 left (19 Dec 2026).
        val b = budget(line("بقالة", 10_000), line("بقالة", 10_000, who = "سالم"))
        val p = Budgets.progress(b, "2026-12-15") { 5_000L }
        assertEquals(1, p.lines.size)
        assertEquals(20_000L, p.budgetedMinor)
        assertEquals(5_000L, p.spentMinor)
        assertEquals(15_000L, p.remainingMinor)
        assertEquals(20_000L, p.lines[0].budgetedMinor)
        assertEquals("أمينة · سالم", p.lines[0].line.responsible)
        assertTrue(!p.over)
    }

    @Test fun aTermIsTheSameObjectAsAMonthWithDifferentDates() {
        // The period is a property, not "this month": a school term is a period like any other.
        val term = Budgets.Period("2026-09-01", "2026-12-20")
        val b = budget(line("رسوم", 900_000), period = term)
        assertEquals(111, Budgets.daysIn(term))
        val p = Budgets.progress(b, "2026-10-16") { 450_000L }
        assertTrue(p.elapsedPermille in 400..420)
    }
    /** A party link on any of the lines it merges survives: taking only the first line's dropped it silently when the first had none. */
    @Test fun theMergeKeepsAPartyLinkThatOnlyOneOfTheLinesCarries() {
        val b = budget(
            Budgets.Line("بقالة", 10_000, "أمينة", null),
            Budgets.Line("بقالة", 10_000, "سالم", "party-7"),
        )
        val merged = Budgets.mergedLines(b)
        assertEquals(1, merged.size)
        assertEquals("party-7", merged.single().partyId)
        assertEquals(20_000L, merged.single().budgetedMinor)
    }

    /**
     * S6, 22 Dec 2026: a period that is over reads as ended, whatever the money did. Last month's budget is a record, not a plan,
     * so it must not say «على المسار» or «تجاوزت» in the new month.
     */
    @Test fun anEndedPeriodReadsEndedWhateverTheMoneyDid() {
        val october = Budgets.Period("2026-10-01", "2026-10-31")
        val b = budget(Budgets.Line("طعام", 10_000L, ""), period = october)
        val over = Budgets.progress(b, "2026-12-22") { 12_000L }
        assertTrue(over.ended)
        assertEquals(Budgets.State.ENDED, over.state)
        // Inside its own period it is live and keeps the sentence about the money.
        val live = Budgets.progress(b, "2026-10-15") { 12_000L }
        assertEquals(false, live.ended)
        assertEquals(Budgets.State.OVER, live.state)
        // The last day of the period is still inside it.
        val lastDay = Budgets.progress(b, "2026-10-31") { 1_000L }
        assertEquals(false, lastDay.ended)
    }
}
