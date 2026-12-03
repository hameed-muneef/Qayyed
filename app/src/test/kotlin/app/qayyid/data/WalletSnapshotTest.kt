package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wallet balance the profile shows, computed from the snapshot's own rows by the same rule the ledger uses: an
 * unallocated payment covers the account's debts as they stand now, oldest first, and what is left is credit.
 */
class WalletSnapshotTest {
    private fun party(id: String) = PartyEntity(id, id, null, true, false, null, 1L)

    private fun entry(id: String, type: String, partyId: String, amt: Long, date: String, currency: String = "YER", purpose: String = "") =
        LedgerEntryEntity(id, "R-$id", type, partyId, Side.RECEIVABLE.name, currency, amt,
            if (type == "PAYMENT") -amt else amt, date, null, null, 1L, null, null, "t", purpose)

    private val parties = listOf(party("salem"), party("nasser"), party("huda"))
    private val entries = listOf(
        // سالم paid 150000 against a 100000 debt: 50000 stays as credit.
        entry("s1", "DEBT", "salem", 100_000, "2026-11-01"),
        entry("s2", "PAYMENT", "salem", 150_000, "2026-11-20", purpose = "wallet_deposit"),
        // ناصر owes 40000 and has paid nothing: no credit at all.
        entry("n1", "DEBT", "nasser", 40_000, "2026-11-02"),
        // هدى paid 30000 with no debt: the whole payment is credit.
        entry("h1", "PAYMENT", "huda", 30_000, "2026-11-03"),
    )
    private val snap = Snapshot(null, listOf("YER"), parties, entries)

    @Test fun theUnspentPartOfAPaymentIsTheWallet() {
        val w = snap.wallet("salem", "YER")
        assertEquals(50_000L, w.total)
        assertEquals(0, w.openDebts.size) // the payment covered the debt in full
    }

    @Test fun aCustomerWhoPaidNothingHasNoWallet() {
        assertEquals(0L, snap.wallet("nasser", "YER").total)
    }

    @Test fun aPaymentWithNoDebtIsAllCredit() {
        assertEquals(30_000L, snap.wallet("huda", "YER").total)
    }

    @Test fun anotherCurrencyIsAnotherWallet() {
        assertEquals(0L, snap.wallet("salem", "USD").total)
    }

    // ---- the totals screen's own line: what the shop is holding, kept apart from what it is owed.

    @Test fun theWalletLineAddsEveryCustomerInOneCurrency() {
        // سالم 50000 + هدى 30000. ناصر owes and has paid nothing, so he holds no money of his own.
        assertEquals(listOf("YER" to 80_000L), snap.walletTotals())
    }

    @Test fun aCurrencyNobodyHoldsMoneyInHasNoLine() {
        // An empty line would read as "zero is owed back", so a currency with no credit simply does not appear.
        assertTrue(snap.walletTotals().none { it.first == "USD" })
    }

    @Test fun anArchivedCustomerStillHoldsHisMoney() {
        // Putting a customer away does not take his money out of the till, and the shop still owes it back.
        val archived = PartyEntity("huda", "huda", null, true, false, archivedAt = 9L, createdAt = 1L)
        val s = Snapshot(null, listOf("YER"), listOf(archived), entries.filter { it.partyId == "huda" })
        assertEquals(listOf("YER" to 30_000L), s.walletTotals())
    }

    @Test fun theReceivableTotalAndTheWalletNeverDoubleCount() {
        // The identity the two numbers keep: receivable + held = the debts still open. A deposit lowers what the
        // customer owes, never the credit line, so no money is counted twice and none goes missing.
        fun openTotal(s: Snapshot) = s.parties.sumOf { p -> s.openDebts(p.id, Side.RECEIVABLE, "YER").sumOf { it.second } }
        fun receivable(s: Snapshot) = s.totals(Side.RECEIVABLE).first { it.first == "YER" }.second
        fun held(s: Snapshot) = s.walletTotals().first { it.first == "YER" }.second
        assertEquals(openTotal(snap), receivable(snap) + held(snap))

        // Now ناصر pays 10000 into his wallet: his open debt drops by 10000 and the credit line does not move,
        // because the money is already covering his debt rather than sitting unspent.
        val withDeposit = Snapshot(null, listOf("YER"), parties,
            entries + entry("n2", "PAYMENT", "nasser", 10_000, "2026-11-05", purpose = "wallet_deposit"))
        assertEquals(openTotal(snap) - 10_000L, openTotal(withDeposit))
        assertEquals(held(snap), held(withDeposit))
        assertEquals(openTotal(withDeposit), receivable(withDeposit) + held(withDeposit))
    }
}
