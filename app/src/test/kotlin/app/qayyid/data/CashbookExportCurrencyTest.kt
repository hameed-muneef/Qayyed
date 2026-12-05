package app.qayyid.data

import app.qayyid.database.BusinessEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/** A report on a book with no currency in use covers the book's own base currency, not a fixed YER. */
class CashbookExportCurrencyTest {
    private val none = CashbookSnapshot(emptyList(), mode = Mode.BUSINESS)

    @Test fun aSaudiBookWithNothingInUseReportsInSar() {
        val ledger = Snapshot(BusinessEntity(name = "x", country = "SA", createdAt = 1L), emptyList(), emptyList(), emptyList())
        assertEquals("SAR", CashbookExport.reportBase(ledger))
    }

    @Test fun aBookWithNoBaseAtAllIsRefusedNotGivenYer() {
        val ledger = Snapshot(null, emptyList(), emptyList(), emptyList())
        try { CashbookExport.reportBase(ledger); fail("a book with no currency was given one") }
        catch (e: IllegalStateException) { /* refused */ }
    }
}
