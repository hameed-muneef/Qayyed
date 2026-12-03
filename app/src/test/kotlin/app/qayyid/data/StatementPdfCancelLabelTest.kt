package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.domain.Side

import org.junit.Assert.assertFalse
import org.junit.Test

/** kotlin.test is not on this module's test classpath, so the file-local assertion keeps the expected, actual, message order. */
private fun assertEquals(expected: Any?, actual: Any?, message: String? = null) {
    if (message == null) org.junit.Assert.assertEquals(expected, actual) else org.junit.Assert.assertEquals(message, expected, actual)
}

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

    /**
     * A cancellation total line: the words in the description column, the figure in the إلغاء column, and nothing in
     * between. Same shape as a cancellation row, so the two lines a reader adds and subtracts sit under the column they
     * belong to.
     */
    @Test fun aCancellationTotalPutsItsFigureInTheCancelColumnAndWordsInTheLabel() {
        val debt = StatementPdf.cancelTotalCells("إلغاء دين", 70_000L)
        assertEquals("إلغاء دين", debt[2], "the label column carries the words only")
        assertEquals("70.00", debt[7], "the figure sits in the إلغاء column")
        assertEquals(listOf("", "", "إلغاء دين", "", "", "", ""), debt.take(7).toList(), "no other cell carries anything")
        val pays = StatementPdf.cancelTotalCells("إلغاء دفعة", 25_000L)
        assertEquals("إلغاء دفعة", pays[2])
        assertEquals("25.00", pays[7])
        assertEquals(listOf("", "", "إلغاء دفعة", "", "", "", ""), pays.take(7).toList())
    }

    @Test fun theLabelCarriesTheDateAndNeverTheFigure() {
        val label = StatementPdf.cancelRowLabel(entry("DEBT", "2026-01-01"))
        assertFalse("the figure belongs to the إلغاء column: $label", label.contains("700"))
        assertFalse("no ISO date reaches a printed label: $label", label.contains("2026-01"))
    }
}
