package app.qayyid.ui

import app.qayyid.data.CashEntry
import app.qayyid.data.CashKind
import app.qayyid.data.CashbookAggregator
import app.qayyid.data.CashbookExport
import app.qayyid.data.CashbookFilter
import app.qayyid.data.CashbookSnapshot
import app.qayyid.data.Mode
import app.qayyid.data.Snapshot
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The «الكل» preview has to name the same currencies the file it describes will carry.
 *
 * It did not. Two rules decided the set: the writer kept only the currencies that hold a row (CashbookExport.targetCurrencies, through
 * CashbookAggregator.unifiedItems), and the preview mapped over every currency the cashbook offers, unconditionally. A book offering YER and
 * USD with rows only in YER showed two sections in the sheet and wrote one in the file - the sheet promising a section the merchant would not
 * find.
 *
 * The fix is one rule instead of two: the sheet asks the writer (exportPreviewCurrencies -> CashbookExport.targetCurrencies), so a currency with
 * no row gets no section in either place, by construction rather than by two rules that happen to agree today. These cases hold that seam, not
 * the two rules behind it.
 */
class ExportAllPreviewMatchesFileTest {

    private fun party() = PartyEntity("p1", "علي", null, true, false, null, 1L)

    private fun entry(id: String, amountMinor: Long, currency: String) =
        LedgerEntryEntity(id, "R-$id", "DEBT", "p1", Side.RECEIVABLE.name, currency, amountMinor, amountMinor,
            "2026-01-01", null, null, 1L, null, null, "t", "")

    /** A book that offers two currencies and holds a row in one of them. */
    private val snapshot = Snapshot(null, listOf("YER", "USD"), listOf(party()), listOf(entry("d1", 10_000L, "YER")))
    private val cash = CashbookSnapshot(
        listOf(CashEntry("c1", CashKind.INCOME, "بيع", "YER", 500L, "2026-01-02")),
        mode = Mode.BUSINESS,
    )
    private val candidates = listOf("YER", "USD")

    @Test fun theAllPreviewNamesTheSameCurrenciesTheAllFileCarries() {
        val fileCurrencies = CashbookExport.targetCurrencies(snapshot, cash, "ALL")
        assertEquals("the file carries the one currency with rows", listOf("YER"), fileCurrencies)

        val sheetCurrencies = exportPreviewCurrencies(snapshot, cash, "ALL", candidates)
        assertEquals("and the sheet names exactly those", fileCurrencies, sheetCurrencies)
    }

    @Test fun aCurrencyWithNoRowGetsNoSectionInTheSheet() {
        val rows = CashbookAggregator.unifiedItems(snapshot, cash)
        val sections = exportPreviewSections(rows, exportPreviewCurrencies(snapshot, cash, "ALL", candidates), null, null, CashbookFilter())
        assertEquals("one section, for the currency that holds the rows", 1, sections.size)
        assertEquals("YER", sections.single().first)
        assertFalse("the empty currency is not promised a section", sections.any { it.first == "USD" })
    }

    @Test fun theSingleCurrencySelectionStillShowsItsOwnSection() {
        // Not an All export: the writer returns the currency asked for, so the sheet keeps showing it even with no rows in the period.
        val rows = CashbookAggregator.unifiedItems(snapshot, cash)
        val sections = exportPreviewSections(rows, exportPreviewCurrencies(snapshot, cash, "USD", candidates), null, null, CashbookFilter())
        assertEquals("the chosen currency is the one section", listOf("USD"), sections.map { it.first })
        assertTrue("and it is empty, because nothing was recorded in it", sections.single().second.items.isEmpty())
    }
}
