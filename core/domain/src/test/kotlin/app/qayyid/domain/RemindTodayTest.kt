package app.qayyid.domain

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RemindTodayTest {
    private fun r(id: String, cur: String, amount: Long, days: Long, phone: String? = "1") = RemindToday.Row(id, id, phone, cur, amount, days)

    @Test fun thresholdIsStrict() {
        val g = RemindToday.groups(listOf(r("a", "YER", 100, 30), r("b", "YER", 100, 31)), 30)
        assertEquals(listOf("b"), g.single().rows.map { it.partyId })
    }

    @Test fun sortsLargestThenOldestPerCurrencyAndNeverMixesCurrencies() {
        val g = RemindToday.groups(listOf(
            r("small", "YER", 10, 90), r("big", "YER", 500, 40), r("tieOld", "YER", 500, 80),
            r("sar", "SAR", 5, 50), r("sar2", "SAR", 7, 35)), 30)
        assertEquals(listOf("YER", "SAR"), g.map { it.currency })
        assertEquals(listOf("tieOld", "big", "small"), g[0].rows.map { it.partyId })
        assertEquals(listOf("sar2", "sar"), g[1].rows.map { it.partyId })
    }

    @Test fun zeroAndNegativeBalancesAreNotListed() {
        assertTrue(RemindToday.groups(listOf(r("z", "YER", 0, 99), r("n", "YER", -5, 99)), 30).isEmpty())
    }

    @Test fun noPhoneRowsStayListed() {
        val g = RemindToday.groups(listOf(r("p", "YER", 5, 99, phone = null)), 30)
        assertNull(g.single().rows.single().phone)
    }

    @Test fun customerWithTwoCurrenciesGetsTwoRows() {
        val g = RemindToday.groups(listOf(r("x", "YER", 5, 99), r("x", "SAR", 5, 99)), 30)
        assertEquals(2, g.size)
    }

    @Test fun aDebtDueInSixtyDaysIsNotLateAtFortyDaysOld() {
        // The tile used to list this party on age alone while the scheduled engine, which reads the due date, did not: the same debt,
        // two answers. Now both ask CollectionRule.
        val today = LocalDate.parse("2026-12-14")
        val row = RemindToday.Row("a", "a", "1", "YER", 100, 40,
            listOf(CollectionFilter.Row.OpenDebt("2026-11-04", "2027-02-12")))
        assertTrue(RemindToday.groups(listOf(row), 30, today).isEmpty(), "a debt not yet due is not late, however old it is")
    }

    @Test fun aDebtAlreadyPastItsDueDateIsLateEvenWhenItIsNew() {
        val today = LocalDate.parse("2026-12-14")
        val row = RemindToday.Row("b", "b", "1", "YER", 100, 6,
            listOf(CollectionFilter.Row.OpenDebt("2026-12-08", "2026-12-10")))
        assertEquals(listOf("b"), RemindToday.groups(listOf(row), 30, today).single().rows.map { it.partyId })
    }

    @Test fun withoutADueDateTheMerchantsAgeNumberStillDecides() {
        val today = LocalDate.parse("2026-12-14")
        val undated = RemindToday.Row("c", "c", "1", "YER", 100, 40, listOf(CollectionFilter.Row.OpenDebt("2026-11-04", null)))
        val young = RemindToday.Row("d", "d", "1", "YER", 100, 10, listOf(CollectionFilter.Row.OpenDebt("2026-12-04", null)))
        assertEquals(listOf("c"), RemindToday.groups(listOf(undated, young), 30, today).single().rows.map { it.partyId })
    }

    @Test fun clampKeepsTheSettingInRange() {
        assertEquals(5, RemindToday.clampDays(-3)); assertEquals(365, RemindToday.clampDays(9999)); assertEquals(30, RemindToday.clampDays(30))
    }

    @Test fun recentMeansWithinThreeDays() {
        val today = LocalDate.parse("2026-06-10")
        assertTrue(RemindToday.remindedRecently("2026-06-10", today))
        assertTrue(RemindToday.remindedRecently("2026-06-07", today))
        assertFalse(RemindToday.remindedRecently("2026-06-06", today))
        assertFalse(RemindToday.remindedRecently(null, today))
        assertFalse(RemindToday.remindedRecently("garbage", today))
        assertTrue(RemindToday.remindedRecently("2026-06-12", today)) // clock moved back: do not nag
        assertEquals(0L, RemindToday.daysSince("2026-06-12", today))
    }
}
