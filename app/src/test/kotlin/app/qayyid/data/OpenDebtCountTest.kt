package app.qayyid.data

import app.qayyid.database.AllocationEntity
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Test

/** The home counts of customers and suppliers who still owe read the open debts, not the netted balance. */
class OpenDebtCountTest {
    private fun entry(id: String, type: String, partyId: String, side: Side, amt: Long, date: String) =
        LedgerEntryEntity(id, "R-$id", type, partyId, side.name, "YER", amt,
            if (type == "PAYMENT") -amt else amt, date, null, null, 1L, null, null, "t")

    // Two debts of 500, one payment of 1500 placed by hand on the first debt only: 500 is still open on the second,
    // 1000 of the payment is credit that never spills. The net is -500, the open debt is 500.
    private val customerEntries = listOf(
        entry("d1", "DEBT", "cust", Side.RECEIVABLE, 500L, "2026-10-01"),
        entry("d2", "DEBT", "cust", Side.RECEIVABLE, 500L, "2026-10-02"),
        entry("p1", "PAYMENT", "cust", Side.RECEIVABLE, 1_500L, "2026-10-03"),
    )
    private val supplierEntries = listOf(
        entry("b1", "DEBT", "sup", Side.PAYABLE, 500L, "2026-10-01"),
        entry("b2", "DEBT", "sup", Side.PAYABLE, 500L, "2026-10-02"),
        entry("q1", "PAYMENT", "sup", Side.PAYABLE, 1_500L, "2026-10-03"),
    )
    private val allocs = listOf(
        AllocationEntity("a1", "p1", "d1", 500L, 1L, null),
        AllocationEntity("a2", "q1", "b1", 500L, 1L, null),
    )
    private val parties = listOf(
        PartyEntity("cust", "عميل", null, true, false, null, 1L),
        PartyEntity("sup", "مورد", null, false, true, null, 1L),
    )
    private val snap = Snapshot(null, listOf("YER"), parties, customerEntries + supplierEntries, allocs)

    @Test fun theNetIsNegativeButTheCustomerStillOwesAndIsCounted() {
        assertEquals(-500L, snap.balance("cust", Side.RECEIVABLE, "YER"))
        assertEquals(500L, snap.openDebts("cust", Side.RECEIVABLE, "YER").sumOf { it.second })
        assertEquals(1, snap.customersWithBalance())
    }

    @Test fun theSupplierTheShopStillOwesIsCountedWhateverCreditHeIsHolding() {
        assertEquals(-500L, snap.balance("sup", Side.PAYABLE, "YER"))
        assertEquals(1, snap.suppliersWithBalance())
    }

    @Test fun aSettledCustomerWithOnlyCreditIsNotCounted() {
        val only = Snapshot(null, listOf("YER"), parties, listOf(entry("p9", "PAYMENT", "cust", Side.RECEIVABLE, 700L, "2026-10-03")))
        assertEquals(0, only.customersWithBalance())
        assertEquals(0, only.suppliersWithBalance())
    }
}
