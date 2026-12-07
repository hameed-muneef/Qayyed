package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The cashbook names the same money by the debt in a personal book and keeps the business words in a business book, and both
 * sets stay reserved so a manual category can never merge with the automatic rows.
 */
class CashbookNamesTest {
    private val parties = listOf(
        PartyEntity("c1", "علي", null, true, false, null, 1L),
        PartyEntity("s1", "سالم", null, false, true, null, 1L),
    )

    private fun payment(id: String, party: String, side: String) =
        LedgerEntryEntity(id, "R-$id", "PAYMENT", party, side, "YER", 500, -500, "2026-11-10", null, null, 1L, null, null, "t")

    private fun ledger() = Snapshot(null, listOf("YER"), parties, listOf(payment("p1", "c1", "RECEIVABLE"), payment("p2", "s1", "PAYABLE")))

    @Test fun aPersonalBookNamesThePaymentByTheDebt() {
        val items = CashbookAggregator.unifiedItems(ledger(), CashbookSnapshot.emptyFor(Mode.PERSONAL))
        assertEquals(ReservedCategories.CUSTOMER_PAYMENTS_PERSONAL, items.first { it.id == "auto_p1" }.category)
        assertEquals(ReservedCategories.SUPPLIER_PAYMENTS_PERSONAL, items.first { it.id == "auto_p2" }.category)
    }

    @Test fun aBusinessBookKeepsItsOwnNames() {
        val items = CashbookAggregator.unifiedItems(ledger(), CashbookSnapshot.emptyFor(Mode.BUSINESS))
        assertEquals("تحصيل عملاء", items.first { it.id == "auto_p1" }.category)
        assertEquals("سداد موردين", items.first { it.id == "auto_p2" }.category)
    }

    @Test fun bothSetsOfNamesStayReservedInEitherBook() {
        for (n in listOf("تحصيل عملاء", "سداد موردين", "تحصيل ديون", "سداد ديون", "  تحصيل ديون "))
            assertTrue(n, ReservedCategories.isReserved(n))
        assertFalse(ReservedCategories.isReserved("بضاعة"))
    }
}
