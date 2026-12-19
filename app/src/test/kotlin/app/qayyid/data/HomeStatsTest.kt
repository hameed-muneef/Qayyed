package app.qayyid.data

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

    private val receivable = mapOf("YER" to 150_000L, "USD" to 12_00L)
    private val payable = mapOf("YER" to 40_000L)

    private fun groups(period: HomeStatsPeriod, display: String? = "YER"): List<HomeStatsGroup> {
        val (from, to) = homeStatsRange(period, today)
        return homeStatsGroups(items, receivable, payable, listOf("YER", "USD"), display, from, to)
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
        // The debts are open balances per currency, not converted into each other.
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
        val week = groups(HomeStatsPeriod.WEEK).first { it.currency == "YER" }
        val month = groups(HomeStatsPeriod.MONTH).first { it.currency == "YER" }
        val year = groups(HomeStatsPeriod.YEAR).first { it.currency == "YER" }
        // 19 Dec 2026 is a Saturday, so this week starts today and holds none of the fixture's rows: the week's figure is zero while the
        // month's is not, which is the selector changing the number rather than the label.
        assertEquals(0L, week.cashOutMinor)
        assertEquals(5_000L, month.cashOutMinor)
        // The June expense is in the year and in no month: the year's figure is larger, which is the selector doing its job.
        assertEquals(95_000L, year.cashOutMinor)
        assertNotEquals("the year and the month print the same figure, so the selector only moves a label", year.cashOutMinor, month.cashOutMinor)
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
}
