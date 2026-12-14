package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** kotlin.test is not on this module's test classpath, so the file-local assertion keeps the expected, actual, message order. */
private fun assertEquals(expected: Any?, actual: Any?, message: String? = null) {
    if (message == null) org.junit.Assert.assertEquals(expected, actual) else org.junit.Assert.assertEquals(message, expected, actual)
}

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

    @Test fun thePayablesCardReadsOpenBillsAndASupplierCreditNeverPullsItDown() {
        // 500 billed, 200 paid: 300 is still open, and that is what the payables card shows.
        assertEquals(listOf("YER" to 30_000L), supplierOnly.openDebtsTotals(Side.PAYABLE))
        // A second supplier was paid more than his bill: his credit is his own and must not reduce what the first is owed.
        val withCredit = snap(
            listOf(party("s1", supplier = true), party("s2", supplier = true)),
            listOf(
                entry("e1", "s1", "DEBT", Side.PAYABLE, 50_000, 50_000),
                entry("e2", "s1", "PAYMENT", Side.PAYABLE, 20_000, -20_000),
                entry("e3", "s2", "DEBT", Side.PAYABLE, 10_000, 10_000),
                entry("e4", "s2", "PAYMENT", Side.PAYABLE, 40_000, -40_000),
            ),
        )
        assertEquals(listOf("YER" to 30_000L), withCredit.openDebtsTotals(Side.PAYABLE), "s2's credit never reduces what s1 is owed")
        // The net, which the net card reads, is the other figure: every entry's effect added up.
        assertEquals(0L, withCredit.totals(Side.PAYABLE).first { it.first == "YER" }.second)
        // The two sides never cross: this shop has no customers.
        assertEquals(emptyList<Pair<String, Long>>(), withCredit.openDebtsTotals())
    }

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
        // The order is the app's one currency order, which the owner set on 14 Dec 2026: SAR, YER, USD, EUR, then the most-used,
        // then the rest by code. The two figures are the same as before and still separate per currency - only their order follows
        // the new head, which is the point of the change. activeCurrencies() below stays the raw list, untouched.
        assertEquals(listOf("SAR" to 7L, "YER" to 100L), s.totals(Side.PAYABLE))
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

    @Test fun theReceivablesCardSumsTheSamePartiesItCounts() {
        val s = snap(
            listOf(party("c1", false, customer = true), party("c2", false, customer = true), party("c3", false, customer = true),
                party("c4", false, customer = true, archived = 5L)),
            listOf(
                entry("d1", "c1", "DEBT", Side.RECEIVABLE, 10_000, 10_000),
                entry("d2", "c2", "DEBT", Side.RECEIVABLE, 20_000, 20_000),
                entry("d3", "c3", "DEBT", Side.RECEIVABLE, 30_000, 30_000),
                entry("d4", "c4", "DEBT", Side.RECEIVABLE, 40_000, 40_000),
            ),
        )
        assertEquals(3, s.customersWithBalance(), "three live customers owe")
        assertEquals(listOf("YER" to 60_000L), s.openDebtsTotals(), "the total is theirs, not 100,000 with the archived one")
    }

    @Test fun theHeldCreditLeavesTheCardWithTheArchivedCustomerLikeTheTotalDoes() {
        val s = snap(
            listOf(party("c1", false, customer = true), party("c2", false, customer = true, archived = 5L)),
            listOf(
                entry("d1", "c1", "DEBT", Side.RECEIVABLE, 10_000, 10_000),
                entry("p1", "c1", "PAYMENT", Side.RECEIVABLE, 15_000, -15_000),
                entry("d2", "c2", "DEBT", Side.RECEIVABLE, 10_000, 10_000),
                entry("p2", "c2", "PAYMENT", Side.RECEIVABLE, 30_000, -30_000),
            ),
        )
        assertEquals(listOf("YER" to 5_000L), s.walletTotals(), "only the live customer's credit is held")
    }
}
