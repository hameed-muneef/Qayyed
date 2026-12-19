package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.domain.Side
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The statistics block's figures, per currency, per period.
 *
 * What it proves: each group is the sum of its own currency's rows and nothing else, a second currency gets its own group rather than
 * being converted into the first, and switching the period changes the numbers rather than only the label.
 */
class HomeStatsTest {
    private fun item(id: String, kind: CashKind, currency: String, amount: Long, date: String, category: String = "بقالة") =
        CashItem(id, kind, CashSource.MANUAL, category, currency, amount, date)

    private val today = LocalDate.parse("2026-12-19")

    private val items = listOf(
        item("y1", CashKind.EXPENSE, "YER", 5_000L, "2026-12-18"),
        item("y2", CashKind.INCOME, "YER", 20_000L, "2026-12-17"),
        item("y3", CashKind.EXPENSE, "YER", 90_000L, "2026-06-01"),   // this year, not this month
        item("d1", CashKind.EXPENSE, "USD", 7_00L, "2026-12-18"),
        item("d2", CashKind.INCOME, "USD", 30_00L, "2026-12-16"),
    )

    /** A debt raised on a date, in the shape the ledger stores: the entry's own date is what puts it in a period. */
    private fun debt(id: String, side: Side, currency: String, amount: Long, date: String) = LedgerEntryEntity(
        id = id, reference = id, type = "DEBT", partyId = "p-" + id, side = side.name, currency = currency,
        amountMinor = amount, effectMinor = amount, entryDate = date, dueDate = null, description = null,
        createdAt = 0L, reversesEntryId = null, correctionOfId = null, actor = "user",
    )

    private val entries = listOf(
        debt("d1", Side.RECEIVABLE, "YER", 150_000L, "2026-12-18"),  // this week, month and year
        debt("d2", Side.RECEIVABLE, "YER", 60_000L, "2026-06-10"),   // this year only
        debt("d3", Side.RECEIVABLE, "USD", 12_00L, "2026-12-17"),
        debt("d4", Side.PAYABLE, "YER", 40_000L, "2026-12-16"),
        debt("d5", Side.PAYABLE, "YER", 90_000L, "2026-03-05"),      // this year only
    )

    /** The same snapshot shape the screen reads, so the test goes through Snapshot.flow exactly as the block does. */
    private val snap = Snapshot(null, listOf("YER", "USD"), emptyList(), entries)

    private fun groups(period: HomeStatsPeriod, display: String? = "YER"): List<HomeStatsGroup> {
        val (from, to) = homeStatsRange(period, today)
        return homeStatsGroups(
            items,
            debtsRaisedIn(snap, Side.RECEIVABLE, from, to),
            debtsRaisedIn(snap, Side.PAYABLE, from, to),
            listOf("YER", "USD"), display, from, to,
        )
    }

    @Test fun theMonthGroupsSumEachCurrencyInItselfAndNothingElse() {
        val g = groups(HomeStatsPeriod.MONTH)
        assertEquals(listOf("YER", "USD"), g.map { it.currency })
        val yer = g.first { it.currency == "YER" }
        val usd = g.first { it.currency == "USD" }
        assertEquals(5_000L, yer.cashOutMinor)
        assertEquals(20_000L, yer.cashInMinor)
        assertEquals(7_00L, usd.cashOutMinor)
        assertEquals(30_00L, usd.cashInMinor)
        // The debts raised in the month, per currency, not converted into each other. The June and March debts are outside it.
        assertEquals(150_000L, yer.debtMineMinor)
        assertEquals(40_000L, yer.debtOnMeMinor)
        assertEquals(12_00L, usd.debtMineMinor)
        assertEquals(0L, usd.debtOnMeMinor)
    }

    @Test fun theDisplayCurrencyComesFirstAndTheOthersFollow() {
        val g = groups(HomeStatsPeriod.MONTH, display = "USD")
        assertEquals("USD", g.first().currency)
        assertEquals("YER", g[1].currency)
    }

    @Test fun aWeekAMonthAndAYearAreThreeDifferentSetsOfNumbers() {
        val month = groups(HomeStatsPeriod.MONTH).first { it.currency == "YER" }
        val year = groups(HomeStatsPeriod.YEAR).first { it.currency == "YER" }
        // 19 Dec 2026 is a Saturday, so this week starts today and holds none of the fixture's rows: the week draws the display currency
        // alone, at zero, and no other group - the selector changes the numbers, not only the label.
        val week = groups(HomeStatsPeriod.WEEK)
        assertEquals("the quiet week did not draw exactly the display currency", listOf("YER"), week.map { it.currency })
        assertEquals(0L, week[0].cashOutMinor)
        assertEquals(5_000L, month.cashOutMinor)
        // The June expense is in the year and in no month: the year's figure is larger, which is the selector doing its job.
        assertEquals(95_000L, year.cashOutMinor)
        assertNotEquals("the year and the month print the same figure, so the selector only moves a label", year.cashOutMinor, month.cashOutMinor)
    }

    /**
     * The owner's answer of 19 Dec 2026: the debts are period-based too. A debt raised in June belongs to the year and to no month, so the
     * two debt figures move with the selector as well.
     */
    @Test fun theDebtFiguresMoveWithThePeriodToo() {
        val month = groups(HomeStatsPeriod.MONTH).first { it.currency == "YER" }
        val year = groups(HomeStatsPeriod.YEAR).first { it.currency == "YER" }
        // The week starts on 19 Dec, so it holds none of the fixture's debts; the month holds the 18 Dec one, the year all of them.
        val week = groups(HomeStatsPeriod.WEEK)
        assertEquals(listOf("YER"), week.map { it.currency })
        assertEquals(0L, week[0].debtMineMinor)
        assertEquals(0L, week[0].debtOnMeMinor)
        assertEquals(150_000L, month.debtMineMinor)
        assertEquals(210_000L, year.debtMineMinor)
        assertEquals(40_000L, month.debtOnMeMinor)
        assertEquals(130_000L, year.debtOnMeMinor)
        assertNotEquals("the debt figures do not move with the period", month.debtMineMinor, year.debtMineMinor)
    }

    @Test fun theWeeksFirstDayIsTheAppsOwnSaturday() {
        // 19 Dec 2026 is a Saturday: the week it falls in starts that day, and yesterday is the week before.
        assertEquals("2026-12-19" to "2026-12-19", homeStatsRange(HomeStatsPeriod.WEEK, today))
        // The day before is a Friday, in the week that began on the 12th and ends on that Friday.
        assertEquals("2026-12-12" to "2026-12-18", homeStatsRange(HomeStatsPeriod.WEEK, today.minusDays(1)))
        assertEquals("2026-12-01" to "2026-12-19", homeStatsRange(HomeStatsPeriod.MONTH, today))
        assertEquals("2026-01-01" to "2026-12-19", homeStatsRange(HomeStatsPeriod.YEAR, today))
        assertTrue(homeStatsRange(HomeStatsPeriod.YEAR, today).first.startsWith("2026-01-01"))
    }
    /**
     * The pair that separates "raised in the period" from "outstanding in the period", which is the difference he chose (19 Dec 2026):
     * a debt raised before the week and paid inside it adds nothing to the week's figure, and a debt raised AND fully paid inside the week
     * still counts.
     */
    @Test fun aDebtCountsWhenItWasRaisedAndNotWhenItWasPaid() {
        val payment = LedgerEntryEntity(
            id = "p1", reference = "P-1", type = "PAYMENT", partyId = "p-d1", side = Side.RECEIVABLE.name, currency = "YER",
            amountMinor = 150_000L, effectMinor = -150_000L, entryDate = "2026-12-19", dueDate = null, description = null,
            createdAt = 0L, reversesEntryId = null, correctionOfId = null, actor = "user",
        )
        val raisedBeforeWeekPaidInside = listOf(
            debt("old", Side.RECEIVABLE, "YER", 150_000L, "2026-12-18"),  // Friday, the week before
            payment,                                                       // paid on the Saturday, inside this week
        )
        val (wFrom, wTo) = homeStatsRange(HomeStatsPeriod.WEEK, today)
        assertEquals(
            "a debt raised before the week added to the week's figure because it was paid inside it",
            mapOf("YER" to 0L),
            debtsRaisedIn(Snapshot(null, listOf("YER"), emptyList(), raisedBeforeWeekPaidInside), Side.RECEIVABLE, wFrom, wTo),
        )
        val raisedAndPaidInside = listOf(
            debt("new", Side.RECEIVABLE, "YER", 25_000L, "2026-12-19"),
            payment.copy(id = "p2", reference = "P-2", amountMinor = 25_000L, effectMinor = -25_000L),
        )
        assertEquals(
            "a debt raised and fully paid inside the week stopped counting",
            mapOf("YER" to 25_000L),
            debtsRaisedIn(Snapshot(null, listOf("YER"), emptyList(), raisedAndPaidInside), Side.RECEIVABLE, wFrom, wTo),
        )
    }

    /**
     * A currency he has switched on but has not touched in the period is not a group: the block used to draw it as four zeros under a
     * currency name (audit of d82b3f22, 19 Dec 2026). SAR is in the book's currency list and has no row anywhere.
     */
    @Test fun aCurrencyWithNothingInThePeriodIsNotAGroup() {
        // The month: SAR has no row anywhere, so it is not a group; YER and USD both have figures and both stay.
        val (from, to) = homeStatsRange(HomeStatsPeriod.MONTH, today)
        val quiet = Snapshot(null, listOf("YER", "USD", "SAR"), emptyList(), entries)
        val month = homeStatsGroups(
            items,
            debtsRaisedIn(quiet, Side.RECEIVABLE, from, to),
            debtsRaisedIn(quiet, Side.PAYABLE, from, to),
            listOf("YER", "USD", "SAR"), "YER", from, to,
        )
        assertTrue("SAR has no figure this month but was drawn as a group", month.none { it.currency == "SAR" })
        assertEquals(listOf("YER", "USD"), month.map { it.currency })
        // The week, where nothing happened at all: the display currency still keeps its group at zero, and nothing else is drawn.
        val (wFrom, wTo) = homeStatsRange(HomeStatsPeriod.WEEK, today)
        val week = homeStatsGroups(
            items,
            debtsRaisedIn(quiet, Side.RECEIVABLE, wFrom, wTo),
            debtsRaisedIn(quiet, Side.PAYABLE, wFrom, wTo),
            listOf("YER", "USD", "SAR"), "YER", wFrom, wTo,
        )
        assertEquals("the quiet week dropped the display currency too", listOf("YER"), week.map { it.currency })
        assertEquals(0L, week[0].cashOutMinor)
        assertEquals(0L, week[0].cashInMinor)
        assertEquals(0L, week[0].debtMineMinor)
        assertEquals(0L, week[0].debtOnMeMinor)
    }

}
