package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C7: a shop with suppliers only (no customers) has real data. HomeScreen is Compose and cannot run on the JVM,
 * so this pins the data it reads: the Snapshot of a supplier-only shop, plus the empty-home rule HomeScreen applies
 * (`snap.parties.isEmpty() && snap.entries.isEmpty()`, written out in [showsEmptyHome]; keep the two in step).
 * Plain JUnit, no Android classes.
 */
class SupplierOnlySnapshotTest {
    private fun party(id: String, supplier: Boolean, customer: Boolean = false, archived: Long? = null) =
        PartyEntity(id, "p-$id", null, customer, supplier, archived, 1L)

    private fun entry(id: String, partyId: String, type: String, side: Side, amount: Long, effect: Long, cur: String = "YER", date: String = "2026-11-01") =
        LedgerEntryEntity(id, "R-$id", type, partyId, side.name, cur, amount, effect, date, null, null, 1L, null, null, "t")

    private fun snap(parties: List<PartyEntity>, entries: List<LedgerEntryEntity>, currencies: List<String> = listOf("YER", "SAR")) =
        Snapshot(null, currencies, parties, entries)

    /** The same rule HomeScreen uses (Snapshot.isEmptyShop), not a copy. */
    private fun showsEmptyHome(s: Snapshot) = s.isEmptyShop

    private val supplierOnly = snap(
        listOf(party("s1", supplier = true)),
        listOf(
            entry("e1", "s1", "DEBT", Side.PAYABLE, 50_000, 50_000),
            entry("e2", "s1", "PAYMENT", Side.PAYABLE, 20_000, -20_000),
        ),
    )

    @Test fun supplierOnlyShopIsNotTheEmptyHome() {
        assertFalse(showsEmptyHome(supplierOnly))
    }

    @Test fun supplierOnlyShopHasNoCustomersAndOneSupplier() {
        assertTrue(supplierOnly.partiesOf(Side.RECEIVABLE).isEmpty())
        assertEquals(1, supplierOnly.partiesOf(Side.PAYABLE).size)
        assertEquals(0, supplierOnly.customersWithBalance())
        assertEquals(1, supplierOnly.suppliersWithBalance())
    }

    @Test fun supplierOnlyTotalsShowPayableOnlyAndNeverSumAcrossSides() {
        assertTrue(supplierOnly.totals(Side.RECEIVABLE).isEmpty())
        assertEquals(listOf("YER" to 30_000L), supplierOnly.totals(Side.PAYABLE))
        assertEquals(30_000L, supplierOnly.balance("s1", Side.PAYABLE, "YER"))
        assertEquals(0L, supplierOnly.balance("s1", Side.RECEIVABLE, "YER"))
    }

    @Test fun supplierOnlyActiveCurrenciesFollowTheEntriesNotTheShopList() {
        assertEquals(listOf("YER"), supplierOnly.activeCurrencies())
    }

    @Test fun supplierOnlyBalancesListOnlyTheCurrencyUsed() {
        assertEquals(listOf("YER" to 30_000L), supplierOnly.balances("s1", Side.PAYABLE))
        assertTrue(supplierOnly.balances("s1", Side.RECEIVABLE).isEmpty())
    }

    @Test fun supplierOnlyWithTwoCurrenciesKeepsEachSeparate() {
        val s = snap(
            listOf(party("s1", supplier = true)),
            listOf(entry("e1", "s1", "DEBT", Side.PAYABLE, 100, 100, "YER"), entry("e2", "s1", "DEBT", Side.PAYABLE, 7, 7, "SAR")),
        )
        assertEquals(listOf("YER" to 100L, "SAR" to 7L), s.totals(Side.PAYABLE))
        assertEquals(listOf("YER", "SAR"), s.activeCurrencies())
    }

    @Test fun archivedOnlyShopWithEntriesIsNotTheEmptyHome() {
        val s = snap(listOf(party("s1", supplier = true, archived = 5L)), listOf(entry("e1", "s1", "DEBT", Side.PAYABLE, 10, 10)))
        assertFalse(showsEmptyHome(s))
        assertTrue(s.partiesOf(Side.PAYABLE).isEmpty()) // archived parties are hidden from the lists, the data still counts
    }

    @Test fun trulyEmptyShopShowsTheEmptyHome() {
        assertTrue(showsEmptyHome(snap(emptyList(), emptyList())))
    }

    @Test fun partyWithoutEntriesYetIsNotTheEmptyHome() {
        assertFalse(showsEmptyHome(snap(listOf(party("s1", supplier = true)), emptyList())))
    }
}
