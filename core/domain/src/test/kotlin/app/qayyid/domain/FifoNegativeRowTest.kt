package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * One row's value must never move another row's money.
 *
 * A debt whose live placements add up to more than the debt itself reaches [CollectionReminders.fifoOpen] as a negative
 * amount. The ledger and the merge checks refuse to create that state, but the function is also handed rows rebuilt from
 * storage (Wallet.state subtracts placements, Store.openDebts subtracts them too), so the arithmetic has to hold even
 * when a row arrives wrong. Before this case, a negative row made the pool GROW: the amount it took off was negative, so
 * "remaining" went up and the next debt was covered with money nobody paid.
 *
 * NOT RUN: written against 79c014d3ac68bc7a47bf4469dc92e3d8c2a581b6 and never executed here.
 */
class FifoNegativeRowTest {
    private fun row(id: String, date: String, amount: Long) = CollectionReminders.FifoDebt(id, date, amount)

    @Test fun anOverPlacedDebtCountsAsNothingAndNeverAsCredit() {
        val rows = listOf(row("d1", "2026-01-01", -100), row("d2", "2026-01-02", 200))
        // 50 paid: the corrupt row must neither open nor spend anything, so d2 keeps 150 open
        assertEquals(listOf("2026-01-02" to 150L), CollectionReminders.fifoOpen(rows, 50))
        // with nothing paid the answer is the same, and the negative row never appears as open
        assertEquals(listOf("2026-01-02" to 200L), CollectionReminders.fifoOpen(rows, 0))
    }

    @Test fun theSameRowsStillCoverOldestFirstWithARealAmount() {
        val rows = listOf(row("d1", "2026-01-01", 100), row("d2", "2026-01-02", 200))
        assertEquals(listOf("2026-01-02" to 100L), CollectionReminders.fifoOpen(rows, 200))
    }

    /** The wallet subtracts placements before it spreads, so the same corrupt row used to inflate the pool there too. */
    @Test fun aWalletWithAnOverPlacedDebtKeepsTheCustomersOtherDebtHonest() {
        val state = Wallet.state(
            listOf(Wallet.Entry("d1", 100, "2026-01-01"), Wallet.Entry("d2", 200, "2026-01-02")),
            listOf(Wallet.Entry("p1", 150, "2026-01-03")),
            listOf(Wallet.Alloc("p1", "d1", 150)), // 50 more than the debt itself: only reachable from a damaged row
        )
        // The payment has a placement, so it is manual credit and never spills onto another debt (Wallet.kt:46-48): d2 stays 200.
        assertEquals(listOf("2026-01-02" to 200L), state.openDebts)
        assertEquals(0L, state.total)
    }
}
