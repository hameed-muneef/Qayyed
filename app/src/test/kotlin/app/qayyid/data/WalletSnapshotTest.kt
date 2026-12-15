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
        val w = snap.wallet("salem", Side.RECEIVABLE, "YER")
        assertEquals(50_000L, w.total)
        assertEquals(0, w.openDebts.size) // the payment covered the debt in full
    }

    @Test fun aCustomerWhoPaidNothingHasNoWallet() {
        assertEquals(0L, snap.wallet("nasser", Side.RECEIVABLE, "YER").total)
    }

    @Test fun aPaymentWithNoDebtIsAllCredit() {
        assertEquals(30_000L, snap.wallet("huda", Side.RECEIVABLE, "YER").total)
    }

    @Test fun anotherCurrencyIsAnotherWallet() {
        assertEquals(0L, snap.wallet("salem", Side.RECEIVABLE, "USD").total)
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

    @Test fun theEstimateCardDoesNotMoveWhenACustomerDeposits() {
        // The estimate card is fed what customers owe. A deposit that no debt uses is money already in the till, so it
        // must not shrink the projection. It used to be fed the net, and the projection dropped by the deposit.
        val withDeposit = Snapshot(null, listOf("YER"), parties,
            entries + entry("h2", "PAYMENT", "huda", 5_000, "2026-11-05", purpose = "wallet_deposit"))
        assertEquals(snap.openDebtsTotals(), withDeposit.openDebtsTotals())
        assertTrue("the net does move, which is why feeding it to the projection was wrong",
            snap.totals(Side.RECEIVABLE) != withDeposit.totals(Side.RECEIVABLE))
    }

    @Test fun anArchivedCustomerIsOutOfTheHeldLineLikeEveryOtherFigureOnTheCards() {
        // Decided after the audit of 4957186: the card, its count and its held line describe the same (live) customers, so an
        // archived customer's credit is not in the held line. This replaces the earlier rule that archived customers were counted.
        val archived = PartyEntity("huda", "huda", null, true, false, archivedAt = 9L, createdAt = 1L)
        val s = Snapshot(null, listOf("YER"), listOf(archived), entries.filter { it.partyId == "huda" })
        assertEquals(emptyList<Pair<String, Long>>(), s.walletTotals())
    }

    @Test fun theReceivableCardShowsWhatIsOwedAndTheWalletLineWhatIsHeld() {
        // سالم holds 500.00 with the shop and ناصر owes 400.00. The card says 400.00 owed, the wallet line says
        // 800.00 held, and neither is pulled down by the other: one customer's credit must not net another's debt.
        assertEquals(listOf("YER" to 40_000L), snap.openDebtsTotals())
        assertEquals(listOf("YER" to 80_000L), snap.walletTotals())
        // The net, which is what totals() is and what the net tile and the reports read, is the difference.
        assertEquals(listOf("YER" to -40_000L), snap.totals(Side.RECEIVABLE).filter { it.first == "YER" })
    }

    @Test fun aWalletDepositNeverPullsDownWhatAnotherCustomerOwes() {
        // The identity: the card (what is owed) minus the wallet line (what is held) is the net balance, which is
        // totals(). The old version of this test asserted the opposite, that the card WAS the net, which pinned the
        // leak instead of guarding it: it would have passed with a customer's credit netting another customer's debt.
        fun openTotal(s: Snapshot) = s.openDebtsTotals().first { it.first == "YER" }.second
        fun net(s: Snapshot) = s.totals(Side.RECEIVABLE).first { it.first == "YER" }.second
        fun held(s: Snapshot) = s.walletTotals().first { it.first == "YER" }.second
        assertEquals(net(snap), openTotal(snap) - held(snap))

        // Now ناصر pays 10000 into his wallet: his open debt drops by 10000 and the credit line does not move,
        // because the money is already covering his debt rather than sitting unspent.
        val withDeposit = Snapshot(null, listOf("YER"), parties,
            entries + entry("n2", "PAYMENT", "nasser", 10_000, "2026-11-05", purpose = "wallet_deposit"))
        assertEquals(openTotal(snap) - 10_000L, openTotal(withDeposit))
        assertEquals(held(snap), held(withDeposit))
        assertEquals(net(withDeposit), openTotal(withDeposit) - held(withDeposit))
    }
}
