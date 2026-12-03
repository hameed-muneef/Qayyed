package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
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
}
