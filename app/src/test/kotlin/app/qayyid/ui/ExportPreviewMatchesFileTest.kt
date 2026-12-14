package app.qayyid.ui

import app.qayyid.data.CashItem
import app.qayyid.data.CashKind
import app.qayyid.data.CashSource
import app.qayyid.data.CashbookFilter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The export sheet's preview has to describe the file it is about to build.
 *
 * The file is built from the ledger and the cash rows and keeps each row's own currency and amount - nothing in it is converted. The preview
 * read the screen's lists instead, which in the one-currency view are rows converted into the base currency. So the count and the three
 * figures described a different set of rows from the file, and the «الكل» chips showed a currency as contributing nothing while the file
 * carried every one of its rows. These cases hold the preview to the stored rows.
 */
class ExportPreviewMatchesFileTest {
    @After fun reset() = OneCurrencyView.clear()

    private fun row(id: String, kind: CashKind, cur: String, minor: Long) =
        CashItem(id, kind, CashSource.MANUAL, "cat", cur, minor, "2026-01-01")

    @Test fun thePreviewCarriesEveryCurrencyTheFileCarries() {
        OneCurrencyView.putRate("USD", 500_000L)
        OneCurrencyView.base = "YER" // the one-currency view is on: the screen's lists are converted rows now
        val rows = listOf(
            row("a", CashKind.INCOME, "YER", 10_000L),
            row("b", CashKind.EXPENSE, "USD", 200L),
        )
        val sections = exportPreviewSections(rows, listOf("YER", "USD"), null, null, CashbookFilter())
        val yer = sections.first { it.first == "YER" }.second
        val usd = sections.first { it.first == "USD" }.second
        assertEquals("the YER rows are the file's YER rows", 1, yer.items.size)
        assertEquals(10_000L, yer.incomeMinor)
        assertEquals("the file carries the USD row, so the preview counts it", 1, usd.items.size)
        assertEquals("and shows its own amount, not a converted one", 200L, usd.expenseMinor)
    }

    @Test fun readingTheConvertedRowsIsWhatEmptiedACurrencyInThePreview() {
        OneCurrencyView.putRate("USD", 500_000L)
        OneCurrencyView.base = "YER"
        val rows = listOf(row("b", CashKind.EXPENSE, "USD", 200L))
        // What the preview used to read: the same row, converted into the base currency.
        val converted = rowsInBase(rows, "YER").first
        val fromConverted = exportPreviewSections(converted, listOf("USD"), null, null, CashbookFilter())
        assertEquals(
            "this is the defect: the converted row carries the base currency, so the USD section comes back empty",
            0,
            fromConverted.single().second.items.size,
        )
        val fromStored = exportPreviewSections(rows, listOf("USD"), null, null, CashbookFilter())
        assertEquals("the stored rows are what the file is built from", 1, fromStored.single().second.items.size)
        assertEquals(200L, fromStored.single().second.expenseMinor)
    }

    @Test fun thePreviewKeepsTheFilesOwnPeriod() {
        val rows = listOf(
            row("in", CashKind.EXPENSE, "YER", 500L).copy(dateIso = "2026-04-10"),
            row("out", CashKind.EXPENSE, "YER", 900L).copy(dateIso = "2026-05-01"),
        )
        // The file's filter is its period alone (the screen builds it that way, from the period and nothing else).
        val fileFilter = CashbookFilter(fromIso = "2026-04-01", toIso = "2026-04-30")
        val sections = exportPreviewSections(rows, listOf("YER"), "2026-04-01", "2026-04-30", fileFilter)
        assertEquals("only the row inside the file's period is counted", 1, sections.single().second.items.size)
        assertEquals(500L, sections.single().second.expenseMinor)
    }
}
