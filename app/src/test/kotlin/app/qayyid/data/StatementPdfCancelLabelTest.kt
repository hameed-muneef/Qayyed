package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The label a PDF statement prints on a cancellation row.
 *
 * A PdfDocument cannot be read back, on a device or under Robolectric, so this pins the label builder the renderer calls
 * rather than the drawn page: the same shape the CSV and the text file print, the date of the entry the cancellation
 * undoes, and never the figure, which has the إلغاء column.
 */
class StatementPdfCancelLabelTest {
    private fun entry(type: String, date: String) =
        LedgerEntryEntity("x1", "R-1", type, "ali", Side.RECEIVABLE.name, "YER", 70_000L, -70_000L, date, null, null, 1L, null, null, "t", "")

    @Test fun aCancellationRowNamesTheEntryItCancelsAndThatEntrysDate() {
        assertEquals("إلغاء قيد: دين 1/1/2026", StatementPdf.cancelRowLabel(entry("DEBT", "2026-01-01")))
        assertEquals("إلغاء قيد: دفعة 2/1/2026", StatementPdf.cancelRowLabel(entry("PAYMENT", "2026-02-01")))
        assertEquals("إلغاء قيد: دين 20/12/2025", StatementPdf.cancelRowLabel(entry("DEBT", "2025-12-20")))
    }

    @Test fun aCancellationWithNoTargetOnTheBookSaysOnlyWhatItIs() {
        assertEquals("إلغاء قيد", StatementPdf.cancelRowLabel(null))
    }

    @Test fun theLabelCarriesTheDateAndNeverTheFigure() {
        val label = StatementPdf.cancelRowLabel(entry("DEBT", "2026-01-01"))
        assertFalse("the figure belongs to the إلغاء column: $label", label.contains("700"))
        assertFalse("no ISO date reaches a printed label: $label", label.contains("2026-01"))
    }
}
