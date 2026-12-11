package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The sharper case for the over-placed debt row: an automatic (unallocated) payment sits in the pool while one debt has
 * more placements than its own amount. The broken arithmetic spent that pool twice, because the negative row's "applied"
 * was negative and made the remaining pool grow; the clamped arithmetic spends it once.
 *
 * The first case in FifoNegativeRowTest has no pool at all, so both versions agree on openDebts there and only
 * state.total separates them (50 against 0). Here state.total is 0 in both versions and openDebts is what separates
 * them: 150 open on d2 before the clamp, 200 after. Money nobody paid covers 50 of the customer's debt in the broken
 * version, which is the figure the merchant would act on.
 *
 * NOT RUN: written against 79c014d3ac68bc7a47bf4469dc92e3d8c2a581b6 and never executed here.
 */
class FifoOverPlacedBesidePoolTest {
    @Test fun anOverPlacedDebtCannotSpendThePoolOnAnotherDebt() {
        val state = Wallet.state(
            listOf(Wallet.Entry("d1", 100, "2026-01-01"), Wallet.Entry("d2", 300, "2026-01-02")),
            // pAuto has no row, so its 100 joins the pool; pManual carries the over-placement, so it is manual credit
            listOf(Wallet.Entry("pAuto", 100, "2026-01-03"), Wallet.Entry("pManual", 150, "2026-01-04")),
            listOf(Wallet.Alloc("pManual", "d1", 150)),
        )
        assertEquals(listOf("2026-01-02" to 200L), state.openDebts)
        assertEquals(0L, state.poolCredit)
        assertEquals(0L, state.manualCredit)
        assertEquals(0L, state.total)
    }

    /** The same arithmetic with no wallet in the way: 100 in the pool, one negative row, one debt of 300. */
    @Test fun theUnitLevelAgreesWithTheWallet() {
        val rows = listOf(
            CollectionReminders.FifoDebt("d1", "2026-01-01", -50),
            CollectionReminders.FifoDebt("d2", "2026-01-02", 300),
        )
        assertEquals(listOf("2026-01-02" to 200L), CollectionReminders.fifoOpen(rows, 100))
    }
}
