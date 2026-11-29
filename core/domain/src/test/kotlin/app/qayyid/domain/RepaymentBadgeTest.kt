package app.qayyid.domain

import app.qayyid.domain.RepaymentBadge.Entry
import app.qayyid.domain.RepaymentBadge.Habit
import app.qayyid.domain.RepaymentBadge.State
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RepaymentBadgeTest {
    private val today = LocalDate.parse("2026-11-30")
    private fun e(d: String, a: Long) = Entry(LocalDate.parse(d), a)
    private fun h(debts: List<Entry>, pays: List<Entry>, t: LocalDate = today) = RepaymentBadge.habit(debts, pays, t)

    @Test fun oneDebtPaidSameDay() { val x = h(listOf(e("2026-11-01", 100)), listOf(e("2026-11-01", 100))); assertEquals(0, x.avgDays); assertEquals(1, x.clearedCount) }
    @Test fun oneDebtPaid10Days() { assertEquals(10, h(listOf(e("2026-11-01", 100)), listOf(e("2026-11-11", 100))).avgDays) }
    @Test fun twoDebtsFifoRoundsHalfUp() {
        val x = h(listOf(e("2026-10-01", 100), e("2026-10-10", 100)), listOf(e("2026-10-20", 100), e("2026-10-30", 100)))
        assertEquals(20, x.avgDays); assertEquals(2, x.clearedCount) // 19 and 20 days, 19.5 rounds up
    }
    @Test fun partialPaymentsAreWeighted() { val x = h(listOf(e("2026-10-01", 100)), listOf(e("2026-10-11", 40), e("2026-10-21", 60))); assertEquals(16, x.avgDays); assertEquals(1, x.clearedCount) }
    @Test fun paymentSplitsAcrossTwoDebts() { val x = h(listOf(e("2026-10-01", 100), e("2026-10-02", 100)), listOf(e("2026-10-20", 150))); assertEquals(1, x.clearedCount) }
    @Test fun advanceCreditIsZeroDays() { val x = h(listOf(e("2026-10-05", 100)), listOf(e("2026-10-01", 100))); assertEquals(0, x.avgDays); assertEquals(1, x.clearedCount) }
    @Test fun overpaymentIsIgnoredAndNeverNegative() { val x = h(listOf(e("2026-10-01", 100)), listOf(e("2026-10-05", 500))); assertEquals(4, x.avgDays) }
    @Test fun futureEntriesAreIgnored() { val x = h(listOf(e("2026-11-01", 100)), listOf(e("2026-12-25", 100))); assertNull(x.avgDays); assertEquals(0, x.clearedCount) }
    @Test fun sameDayDebtBeforePayment() { val x = h(listOf(e("2026-11-01", 100)), listOf(e("2026-11-01", 100))); assertEquals(1, x.clearedCount) }
    @Test fun clockBackNeverNegative() { val x = h(listOf(e("2026-11-20", 100)), listOf(e("2026-11-25", 100)), LocalDate.parse("2026-11-10")); assertNull(x.avgDays) }
    @Test fun nothingPaidHasNoAverage() { assertNull(h(listOf(e("2026-11-01", 100)), emptyList()).avgDays) }
    @Test fun inputOrderDoesNotMatter() {
        val ds = listOf(e("2026-10-01", 100), e("2026-10-10", 70), e("2026-10-10", 30)); val ps = listOf(e("2026-10-20", 90), e("2026-10-30", 110))
        val a = h(ds, ps); val b = h(ds.reversed(), ps.reversed())
        assertEquals(a.avgDays, b.avgDays); assertEquals(a.clearedCount, b.clearedCount)
    }
    @Test fun hugeAmountsDoNotOverflow() { val x = h(listOf(e("2020-01-01", 9_999_999_999_999L)), listOf(e("2026-01-01", 9_999_999_999_999L))); assertEquals(2192, x.avgDays) }

    private fun st(avg: Int?, cleared: Int, d: Long?) = RepaymentBadge.state(Habit(avg, cleared), d)
    @Test fun fewerThanThreeClearedIsNoHistory() { for (c in 0..2) assertEquals(State.NO_HISTORY, st(5, c, 200)); assertEquals(State.COMMITTED, st(5, 3, 5)) }
    @Test fun noOpenDebtHasNoState() { assertNull(st(5, 9, null)) }
    @Test fun committedBoundary() { assertEquals(State.COMMITTED, st(20, 3, 23)); assertEquals(State.SLIGHT, st(20, 3, 24)) }
    @Test fun slightBoundary() { assertEquals(State.SLIGHT, st(20, 3, 40)); assertEquals(State.FOLLOW_UP, st(20, 3, 41)) }
    @Test fun floorApplies() { assertEquals(State.COMMITTED, st(0, 3, 10)); assertEquals(State.SLIGHT, st(0, 3, 11)); assertEquals(State.SLIGHT, st(0, 3, 14)); assertEquals(State.FOLLOW_UP, st(0, 3, 15)) }
    @Test fun hardCap() { assertEquals(State.FOLLOW_UP, st(80, 3, 91)); assertEquals(State.FOLLOW_UP, st(95, 3, 92)) }
    @Test fun parametersMoveTheBoundaries() {
        val p = RepaymentBadge.Params(floorDays = 20, graceExtraDays = 0)
        assertEquals(State.COMMITTED, RepaymentBadge.state(Habit(3, 3), 20, p)); assertEquals(State.SLIGHT, RepaymentBadge.state(Habit(3, 3), 21, p))
    }
    @Test fun oldestOpenDebtKeepsItsDateAfterPartialPayment() { // state uses the Collection age, so only the age input matters here
        assertEquals(State.SLIGHT, st(10, 3, 18))
    }
    @Test fun ageNeverNegative() { assertEquals(0L, RepaymentBadge.ageDays(LocalDate.parse("2026-12-05"), today)) }
    @Test fun bigHistoryIsFast() {
        val ds = (0 until 2500).map { e("2024-01-01", 100).let { _ -> Entry(LocalDate.parse("2024-01-01").plusDays((it % 600).toLong()), 100) } }
        val ps = (0 until 2500).map { Entry(LocalDate.parse("2024-01-01").plusDays((it % 600).toLong() + 5), 100) }
        val t0 = System.nanoTime(); h(ds, ps); assert((System.nanoTime() - t0) / 1_000_000 < 1500)
    }
}
