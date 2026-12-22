package app.qayyid.data

import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import app.qayyid.ui.DebtsTabRows
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The two figures «ديون» shows about money held for a party, and the archived party that still holds some.
 *
 * The credit line on this tab is the credit LEFT after open invoices (max(0, held - open)), while home and the statement show the gross
 * held figure. Both are honest and they are not the same number, so the tab names its measure and shows the held figure beside it. The
 * mixed cases are here because the existing wallet case only covers the state where the party owes nothing and the two agree
 * (SupplierStatementWalletTest, deep check 22 Dec 2026).
 */
class DebtsTabRowsTest {
    private val supplier = PartyEntity("s1", "المورد", null, false, true, null, 1L)
    private val archivedSupplier = PartyEntity("s2", "مورد محفوظ", null, false, true, 99L, 1L)

    /** A party's balance on a side: what he owes minus what is held for him. */
    private fun balance(open: Map<String, Long>, held: Map<String, Long>) = { id: String, _: Side, _: String ->
        (open[id] ?: 0L) - (held[id] ?: 0L)
    }

    @Test fun tenThousandOpenWithThreeThousandHeldShowsNoCreditLineButTheMoneyIsStillReachable() {
        val credits = DebtsTabRows.credits(listOf(supplier), Side.PAYABLE, listOf("YER"), balance(mapOf("s1" to 10_000L), mapOf("s1" to 3_000L)))
        assertEquals("open invoices swallow the credit: the line is net, so it is empty and must not read as everything held", 0, credits.size)
        // The gross is a different function the screen reads beside it, and it is what makes the money reachable.
        assertEquals(3_000L, Snapshot(null, listOf("YER"), listOf(supplier),
            listOf(LedgerPayment("s1", 3_000L))).walletTotals(Side.PAYABLE).firstOrNull { it.first == "YER" }?.second)
    }

    @Test fun twoThousandOpenWithFiveThousandHeldShowsTheDifferenceNotTheWhole() {
        val credits = DebtsTabRows.credits(listOf(supplier), Side.PAYABLE, listOf("YER"), balance(mapOf("s1" to 2_000L), mapOf("s1" to 5_000L)))
        assertEquals("the credit line is the difference, not the gross", listOf("YER" to 3_000L), credits)
    }

    @Test fun anArchivedPartyHoldingMoneyIsCountedOnBothSides() {
        val n = DebtsTabRows.archivedWithMoney(listOf(supplier, archivedSupplier), listOf("YER")) { id, _, _ -> if (id == "s2") 4_000L else 0L }
        assertEquals("an archived party holding money is on no list and must be counted here", 1, n)
        assertEquals("an archived party holding nothing is not counted", 0,
            DebtsTabRows.archivedWithMoney(listOf(archivedSupplier), listOf("YER")) { _, _, _ -> 0L })
    }

    /** The one ledger row the wallet figure is built from, in the shape the snapshot reads. */
    private fun LedgerPayment(partyId: String, amountMinor: Long) = app.qayyid.database.LedgerEntryEntity(
        "w-" + partyId, "R-w", "PAYMENT", partyId, Side.PAYABLE.name, "YER", amountMinor, -amountMinor,
        "2026-12-01", null, null, 1L, null, null, "t",
    )
}
