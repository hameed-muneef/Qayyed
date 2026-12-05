package app.qayyid.export

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A cancelled debt is not a payment: it has its own column and its own word, and a cancelled pair is in neither total. */
class CancellationRowTest {
    private fun sheetOf(b: ByteArray): String {
        var out = ""
        ZipInputStream(ByteArrayInputStream(b)).use { z -> while (true) { val e = z.nextEntry ?: break; val t = String(z.readBytes(), Charsets.UTF_8); if (e.name == "xl/worksheets/sheet1.xml") out = t } }
        return out
    }

    // A 70.00 debt entered by mistake and cancelled, then a real 30.00 debt and a 10.00 payment. The balance ends at 20.00.
    private val rows = listOf(
        XlsxStatement.Row("2026-01-01", "D-1", "دين عنده - ملغى", 7_000L, 7_000L),
        XlsxStatement.Row("2026-01-02", "X-2", "إلغاء قيد: دين 1/1/2026", -7_000L, 0L, cancel = true),
        XlsxStatement.Row("2026-01-03", "D-3", "دين عنده", 3_000L, 3_000L),
        XlsxStatement.Row("2026-01-04", "P-4", "دفع لي", -1_000L, 2_000L),
    )

    private fun rowXml(sheet: String, ref: String) =
        Regex("<row [^>]*>.*?</row>", RegexOption.DOT_MATCHES_ALL).findAll(sheet).map { it.value }.single { it.contains(ref) }

    /**
     * A cell's text. A total cell carries its formula before its value and an unused column is an empty text cell, so
     * both shapes are read. The writer emits every column on every row, so a missing cell means the wrong column was
     * asked for: it fails here with that message instead of reading as an empty cell.
     */
    private fun cell(row: String, col: String): String =
        Regex("""<c r="$col\d+"[^>]*>(?:<f>[^<]*</f>)?(?:<v>([^<]*)</v>|<is><t[^>]*>([^<]*)</t></is>)""").find(row)
            ?.let { it.groupValues[1] + it.groupValues[2] }
            ?: error("no cell in column $col: the writer emits every column on every row")

    @Test fun theCancellationRowHasItsFigureInTheCancelColumnOnly() {
        val sheet = sheetOf(XlsxStatement.build(null, "علي", "العميل", "ريال يمني", "2026-11-29", Unsigned.BALANCE_COLUMN, rows, 2_000L, debtLabel = "دين عنده", paymentLabel = "دفع لي"))
        val cancel = rowXml(sheet, "X-2")
        assertEquals("", cell(cancel, "D"), "not a payment")
        assertEquals("", cell(cancel, "E"), "not a debt")
        assertEquals("70.00", cell(cancel, "H"))
        assertTrue(sheet.contains(">" + Unsigned.CANCEL_COLUMN + "<"), "the column is headed with its word")
    }

    @Test fun aCancelledPairSitsInItsColumnAndItsCancelTotalTakesItBackOut() {
        val sheet = sheetOf(XlsxStatement.build(null, "علي", "العميل", "ريال يمني", "2026-11-29", Unsigned.BALANCE_COLUMN, rows, 2_000L, debtLabel = "دين عنده", paymentLabel = "دفع لي"))
        // The cancelled 70.00 debt still stands on its own row, so the debt total is the whole column and a SUM over
        // it is right; the cancellation total below takes the same 70.00 back out.
        assertTrue(rowXml(sheet, ">إجمالي دين عنده<").contains("<f>SUM(E"), "the debts total is a real sum over the debts column")
        assertEquals("100.00", cell(rowXml(sheet, ">إجمالي دين عنده<"), "E"))
        assertEquals("10.00", cell(rowXml(sheet, ">إجمالي دفع لي<"), "D"))
        assertEquals("70.00", cell(rowXml(sheet, ">" + Unsigned.CANCEL_DEBT_TOTAL + "<"), "H"))
        assertFalse(sheet.contains(">" + Unsigned.CANCEL_PAYMENT_TOTAL + "<"), "nothing cancelled a payment here, so that line is not printed")
        // 0 + 100.00 - 10.00 - 70.00 = 20.00, the closing figure.
        assertEquals("20.00", cell(rowXml(sheet, ">" + Unsigned.CUSTOMER_OWED_SUMMARY + "<"), "F"))
    }

    @Test fun withNoCancellationTheTotalsStayRealFormulasAndNoCancelLineIsPrinted() {
        val plain = listOf(rows[2], rows[3])
        val sheet = sheetOf(XlsxStatement.build(null, "علي", "العميل", "ريال يمني", "2026-11-29", Unsigned.BALANCE_COLUMN, plain, 2_000L, debtLabel = "دين عنده", paymentLabel = "دفع لي"))
        assertTrue(sheet.contains("SUM("), "unchanged when nothing is cancelled")
        assertFalse(sheet.contains(">" + Unsigned.CANCEL_DEBT_TOTAL + "<") || sheet.contains(">" + Unsigned.CANCEL_PAYMENT_TOTAL + "<"), "no cancellation, no cancellation total")
    }
}
