package app.qayyid.data

import app.qayyid.S
import app.qayyid.database.BusinessEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The source column of a cashbook report says where a row came from. In the business book that includes who: a customer or a
 * supplier. The personal book has neither, so its automatic rows must not borrow those two nouns; the label says the row was
 * made automatically and nothing more.
 */
class CashbookExportSourceWordsTest {
    private val personal = Snapshot(null, listOf("YER"), emptyList(), emptyList())
    private val business = Snapshot(
        BusinessEntity(name = "محل", country = "YE", createdAt = 0L),
        listOf("YER"), emptyList(), emptyList(),
    )

    @Test fun thePersonalBookNeverCallsARowACustomerOrASupplier() {
        for (s in CashSource.values()) {
            val label = CashbookExport.sourceLabel(personal, s)
            assertFalse("$s in the personal book: $label", label.contains(S.kindCustomer))
            assertFalse("$s in the personal book: $label", label.contains(S.kindSupplier))
        }
        assertEquals("تلقائي", CashbookExport.sourceLabel(personal, CashSource.AUTO_CUSTOMER))
        assertEquals("تلقائي", CashbookExport.sourceLabel(personal, CashSource.AUTO_SUPPLIER))
        assertEquals("يدوي", CashbookExport.sourceLabel(personal, CashSource.MANUAL))
    }

    @Test fun theBusinessBookStillNamesThePartyItCameFrom() {
        assertEquals("تلقائي · " + S.kindCustomer, CashbookExport.sourceLabel(business, CashSource.AUTO_CUSTOMER))
        assertEquals("تلقائي · " + S.kindSupplier, CashbookExport.sourceLabel(business, CashSource.AUTO_SUPPLIER))
        assertEquals("يدوي", CashbookExport.sourceLabel(business, CashSource.MANUAL))
    }
}
