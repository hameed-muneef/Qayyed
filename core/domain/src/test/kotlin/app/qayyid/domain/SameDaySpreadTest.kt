package app.qayyid.domain

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * V8: which of two same-day debts the read-time spread covers first.
 *
 * Before this, the tie-break was the row id, which is a random UUID: the same two debts could be covered in either
 * order, and the order could differ from the one the write path allocated in. Now it is the moment the row was written,
 * then its reference, and only then the id.
 */
class SameDaySpreadTest {
    private val day = "2026-03-01"

    @Test fun theEarlierWrittenDebtIsCoveredFirstEvenWhenItsIdSortsLast() {
        val debts = listOf(
            CollectionReminders.FifoDebt("z-written-first", day, 100, created = 1_000L),
            CollectionReminders.FifoDebt("a-written-second", day, 200, created = 2_000L),
        )
        // 150 covers the 100 in full and leaves 50 on the 200.
        assertEquals(listOf(day to 150L), CollectionReminders.fifoOpen(debts, 150))
    }

    @Test fun withTheSameWrittenTimeTheReferenceDecides() {
        val debts = listOf(
            CollectionReminders.FifoDebt("z-written-first", day, 100, 1_000L, "D-000001"),
            CollectionReminders.FifoDebt("a-written-second", day, 200, 1_000L, "D-000002"),
        )
        assertEquals(listOf(day to 150L), CollectionReminders.fifoOpen(debts, 150))
    }

    @Test fun aCallerWithOnlyAnIdKeepsTheOldRule() {
        // The defaults leave created at 0 and the reference equal to the id, so nothing that predates this changes.
        val debts = listOf(
            CollectionReminders.FifoDebt("b", day, 100),
            CollectionReminders.FifoDebt("a", day, 200),
        )
        assertEquals(listOf(day to 50L, day to 100L), CollectionReminders.fifoOpen(debts, 150))
    }

    @Test fun theBadgeClearsTheSameDebtTheSpreadClears() {
        val debts = listOf(
            RepaymentBadge.Entry("z-written-first", LocalDate.parse(day), 100, 1_000L),
            RepaymentBadge.Entry("a-written-second", LocalDate.parse(day), 200, 2_000L),
        )
        val payments = listOf(RepaymentBadge.Entry("p1", LocalDate.parse(day), 150, 3_000L))
        val habit = RepaymentBadge.habit(debts, payments, emptyList(), LocalDate.parse("2026-03-10"))
        // The 100 is cleared in full; on the old id order the 200 came first and nothing was cleared.
        assertEquals(1, habit.clearedCount)
    }
}
