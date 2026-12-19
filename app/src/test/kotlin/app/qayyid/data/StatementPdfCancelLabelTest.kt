package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.domain.Side

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        // 2 January: the same string the CSV prints for a payment dated 2026-01-02, so a month-first formatter reads 1/2.
        // A sentence names the act («دفعة»); the column header is the one that became «ما تم دفعه» on 19 Dec 2026.
        assertEquals("إلغاء قيد: دفعة 2/1/2026", StatementPdf.cancelRowLabel(entry("PAYMENT", "2026-01-02")))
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
        val debt = StatementPdf.cancelTotalCells("إلغاء دين", 70_000L, "YER")
        assertEquals("إلغاء دين", debt[2], "the label column carries the words only")
        assertEquals("700", debt[7], "the figure sits in the إلغاء column")
        assertEquals(listOf("", "", "إلغاء دين", "", "", "", ""), debt.take(7).toList(), "no other cell carries anything")
        val pays = StatementPdf.cancelTotalCells("إلغاء دفعة", 25_000L, "YER")
        assertEquals("إلغاء دفعة", pays[2])
        assertEquals("250", pays[7])
        assertEquals(listOf("", "", "إلغاء دفعة", "", "", "", ""), pays.take(7).toList())
    }


    /**
     * A cancellation row's figure belongs to the إلغاء column and is the amount the row undoes without its sign. The column
     * looks at the row's type and effect only, never at whether the entry it undoes is still on the book, so the figure is
     * the same either way: 700 for the 70_000 minor the fixture carries, and 70 at a tenth of the size.
     */
    @Test fun theCancellationFigureIsTheEntrysAmountAndOnlyInTheCancelColumn() {
        assertEquals("700", StatementPdf.cancelCellMinor("REVERSAL", -70_000L)?.let { StatementPdf.money(it, "YER") })
        assertEquals("70", StatementPdf.cancelCellMinor("REVERSAL", -7_000L)?.let { StatementPdf.money(it, "YER") })
        // A debt and a payment have their own columns; the cancel column stays empty for both.
        assertNull(StatementPdf.cancelCellMinor("DEBT", 70_000L))
        assertNull(StatementPdf.cancelCellMinor("PAYMENT", -70_000L))
    }

    @Test fun theLabelCarriesTheDateAndNeverTheFigure() {
        val label = StatementPdf.cancelRowLabel(entry("DEBT", "2026-01-01"))
        assertFalse("the figure belongs to the إلغاء column: $label", label.contains("700"))
        assertFalse("no ISO date reaches a printed label: $label", label.contains("2026-01"))
    }
}
