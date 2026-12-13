package app.qayyid.data

import app.qayyid.domain.Currencies
import app.qayyid.domain.amountText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/**
 * The four things the other side flagged as unverified when it wrote the period summary card, checked against the rule that
 * draws it: a cancelled row leaves the period it was counted in, a future-dated row stays out of a period that ends today,
 * the week runs Saturday to Friday by the owner's decision of 13 Dec 2026, and the figures are minor units of their own
 * currency whether it has no decimals or three.
 */
class CashbookPeriodSummaryTest {
    private fun item(
        id: String,
        kind: CashKind,
        amount: Long,
        date: String,
        currency: String = "YER",
        cancelled: Boolean = false,
    ) = CashItem(id, kind, CashSource.MANUAL, "عام", currency, amount, date, cancelled = cancelled)

    private fun totals(items: List<CashItem>, currency: String = "YER", period: CashbookSummaryPeriod = CashbookSummaryPeriod.MONTH, today: LocalDate) =
        CashbookPeriodSummaryRules.totals(items, currency, period, today)

    @Test fun aCancelledRowLeavesThePeriodItWasCountedIn() {
        val today = LocalDate.parse("2026-12-13")
        val live = item("in", CashKind.INCOME, 1_000, "2026-12-10")
        val gone = item("out", CashKind.EXPENSE, 400, "2026-12-11")

        val counted = totals(listOf(live, gone), today = today)
        assertEquals(1_000L, counted.inflowMinor)
        assertEquals(400L, counted.outflowMinor)
        assertEquals(600L, counted.netMinor)

        // The row is cancelled after the fact: it stays in the feed, marked, and counts nothing anywhere.
        val after = totals(listOf(live, gone.copy(cancelled = true)), today = today)
        assertEquals(1_000L, after.inflowMinor)
        assertEquals(0L, after.outflowMinor)
        assertEquals(1_000L, after.netMinor)
    }

    @Test fun aFutureDatedRowStaysOutOfAPeriodThatEndsToday() {
        val today = LocalDate.parse("2026-12-13")
        val items = listOf(
            item("today", CashKind.INCOME, 500, "2026-12-13"),
            item("tomorrow", CashKind.INCOME, 900, "2026-12-14"),
            item("next-year", CashKind.EXPENSE, 700, "2027-01-02"),
        )
        for (period in CashbookSummaryPeriod.values()) {
            val t = totals(items, period = period, today = today)
            assertEquals(period.name, 500L, t.inflowMinor)
            assertEquals(period.name, 0L, t.outflowMinor)
        }
    }

    @Test fun theWeekRunsSaturdayToFriday() {
        // 2026-12-13 is a Sunday, so its week opened on Saturday the 12th and closes on Friday the 18th.
        val sunday = LocalDate.parse("2026-12-13")
        assertEquals("2026-12-12", CashbookPeriodSummaryRules.bounds(CashbookSummaryPeriod.WEEK, sunday).fromIso)
        val items = listOf(
            item("friday", CashKind.INCOME, 100, "2026-12-11"),
            item("saturday", CashKind.INCOME, 200, "2026-12-12"),
            item("sunday", CashKind.INCOME, 400, "2026-12-13"),
        )
        val week = totals(items, period = CashbookSummaryPeriod.WEEK, today = sunday)
        assertEquals("Saturday belongs to the new week", 600L, week.inflowMinor)
        // Friday's row is in the month, not the week: it is not lost, it is in the period that contains it.
        assertEquals(700L, totals(items, period = CashbookSummaryPeriod.MONTH, today = sunday).inflowMinor)

        // The same holds on a Saturday: its own week starts that day.
        val saturday = LocalDate.parse("2026-12-19")
        assertEquals("2026-12-19", CashbookPeriodSummaryRules.bounds(CashbookSummaryPeriod.WEEK, saturday).fromIso)
        assertEquals(0L, totals(items, period = CashbookSummaryPeriod.WEEK, today = saturday).inflowMinor)
    }

    @Test fun figuresAreMinorUnitsOfTheirOwnCurrencyZeroAndThreeDecimals() {
        val today = LocalDate.parse("2026-12-13")
        // A currency with no decimals and one with three are summed in their own minor units, never rescaled to two.
        val items = listOf(
            item("kwd-in", CashKind.INCOME, 1_234, "2026-12-13", currency = "KWD"),
            item("kwd-out", CashKind.EXPENSE, 234, "2026-12-13", currency = "KWD"),
            item("jpy-in", CashKind.INCOME, 5_000, "2026-12-13", currency = "JPY"),
        )
        val kwd = totals(items, currency = "KWD", today = today)
        assertEquals(1_234L, kwd.inflowMinor)
        assertEquals(234L, kwd.outflowMinor)
        assertEquals(1_000L, kwd.netMinor)
        // Three decimals of its own currency: 1.234 KWD is 1234 minor units, not 123.4 and not 12.34. A round figure drops
        // the fraction (amountText's own rule), so the round net reads "1".
        assertEquals("1.234", amountText(kwd.inflowMinor, Currencies.exponent("KWD")))
        assertEquals("1", amountText(kwd.netMinor, Currencies.exponent("KWD")))

        val jpy = totals(items, currency = "JPY", today = today)
        assertEquals(5_000L, jpy.inflowMinor)
        assertEquals(0L, jpy.outflowMinor)
        assertEquals("5,000", amountText(jpy.inflowMinor, Currencies.exponent("JPY")))

        // Two currencies are never added into one number: each has its own figures.
        val both = CashbookPeriodSummaryRules.totalsByCurrency(items, listOf("KWD", "JPY"), CashbookSummaryPeriod.MONTH, today)
        assertEquals(listOf("KWD", "JPY"), both.map { it.currency })
        assertEquals(listOf(1_000L, 5_000L), both.map { it.netMinor })
    }

    @Test fun theAllPeriodCoversEveryPastRowAndStillStopsToday() {
        val today = LocalDate.parse("2026-12-13")
        val items = listOf(
            item("old", CashKind.INCOME, 100, "2024-01-05"),
            item("now", CashKind.INCOME, 200, "2026-12-13"),
            item("later", CashKind.INCOME, 400, "2026-12-20"),
        )
        val all = totals(items, period = CashbookSummaryPeriod.ALL, today = today)
        val b = CashbookPeriodSummaryRules.bounds(CashbookSummaryPeriod.ALL, today)
        assertNull("no start at all, so every past row is inside", b.fromIso)
        assertEquals(today.toString(), b.toIso)
        assertEquals(300L, all.inflowMinor) // the future row is still outside: «الكل» ends today
    }

    @Test fun theCardAndTheListAgreeOnTheSameRowSetForEveryPeriod() {
        // The card is handed the same bounds the movements list is handed, so this is the property that keeps them together:
        // for every period, totalling by period and totalling by that period's bounds are the same figures.
        val today = LocalDate.parse("2026-12-13")
        val items = listOf(
            item("jan", CashKind.INCOME, 111, "2026-01-02"),
            item("sat", CashKind.INCOME, 222, "2026-12-12"),
            item("sun", CashKind.EXPENSE, 333, "2026-12-13"),
            item("future", CashKind.INCOME, 999, "2027-01-01"),
            item("gone", CashKind.EXPENSE, 444, "2026-12-13", cancelled = true),
        )
        for (period in CashbookSummaryPeriod.values()) {
            val byPeriod = CashbookPeriodSummaryRules.totals(items, "YER", period, today)
            val byBounds = CashbookPeriodSummaryRules.totalsBetween(items, "YER", CashbookPeriodSummaryRules.bounds(period, today))
            assertEquals(period.name, byPeriod.inflowMinor, byBounds.inflowMinor)
            assertEquals(period.name, byPeriod.outflowMinor, byBounds.outflowMinor)
            assertEquals(period.name, byPeriod.netMinor, byBounds.netMinor)
        }
    }

    @Test fun aPeriodWhoseOnlyRowsAreCancelledReadsAsNothingNotAsZeros() {
        val today = LocalDate.parse("2026-12-13")
        val items = listOf(
            item("a", CashKind.INCOME, 500, "2026-12-13", cancelled = true),
            item("b", CashKind.EXPENSE, 300, "2026-12-13", cancelled = true),
        )
        val t = totals(items, period = CashbookSummaryPeriod.TODAY, today = today)
        // Nothing moved, so the card leaves the currency out and prints «لا حركة في هذه الفترة» instead of three zeros.
        assertEquals(0L, t.inflowMinor)
        assertEquals(0L, t.outflowMinor)
        assertEquals(0L, t.netMinor)
    }
}
