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
        XlsxStatement.Row("2026-01-01", "D-1", "دين عنده - ملغى", 7_000L, 7_000L, struck = true),
        XlsxStatement.Row("2026-01-02", "X-2", "إلغاء قيد: دين 1/1", -7_000L, 0L, cancel = true),
        XlsxStatement.Row("2026-01-03", "D-3", "دين عنده", 3_000L, 3_000L),
        XlsxStatement.Row("2026-01-04", "P-4", "دفع لي", -1_000L, 2_000L),
    )

    private fun rowXml(sheet: String, ref: String) =
        Regex("<row [^>]*>.*?</row>", RegexOption.DOT_MATCHES_ALL).findAll(sheet).map { it.value }.single { it.contains(ref) }

    private fun cell(row: String, col: String): String =
        Regex("""<c r="$col\d+"[^>]*>(?:<v>([^<]*)</v>|<is><t[^>]*>([^<]*)</t></is>)""").find(row)!!.let { it.groupValues[1] + it.groupValues[2] }

    @Test fun theCancellationRowHasItsFigureInTheCancelColumnOnly() {
        val sheet = sheetOf(XlsxStatement.build(null, "علي", "العميل", "ريال يمني", "2026-11-29", Unsigned.BALANCE_COLUMN, rows, 2_000L, debtLabel = "دين عنده", paymentLabel = "دفع لي"))
        val cancel = rowXml(sheet, "X-2")
        assertEquals("", cell(cancel, "D"), "not a payment")
        assertEquals("", cell(cancel, "E"), "not a debt")
        assertEquals("70.00", cell(cancel, "H"))
        assertTrue(sheet.contains(">" + Unsigned.CANCEL_COLUMN + "<"), "the column is headed with its word")
    }

    @Test fun aCancelledPairIsInNeitherTotalAndTheClosingLineIsTheRunningBalance() {
        val sheet = sheetOf(XlsxStatement.build(null, "علي", "العميل", "ريال يمني", "2026-11-29", Unsigned.BALANCE_COLUMN, rows, 2_000L, debtLabel = "دين عنده", paymentLabel = "دفع لي"))
        val debtsTotal = rowXml(sheet, ">إجمالي دين عنده<")
        val paysTotal = rowXml(sheet, ">إجمالي دفع لي<")
        assertEquals("30.00", cell(debtsTotal, "E"), "the cancelled 70.00 is not in the debts total")
        assertEquals("10.00", cell(paysTotal, "D"), "and its cancellation is not in the payments total")
        assertFalse(sheet.contains("SUM("), "with a row left out the totals are plain numbers, not column sums that would count it")
        val closing = rowXml(sheet, ">" + Unsigned.CUSTOMER_OWED_SUMMARY + "<")
        assertEquals("20.00", cell(closing, "F"))
    }

    @Test fun withNoCancellationTheTotalsStayRealFormulas() {
        val plain = listOf(rows[2], rows[3])
        val sheet = sheetOf(XlsxStatement.build(null, "علي", "العميل", "ريال يمني", "2026-11-29", Unsigned.BALANCE_COLUMN, plain, 2_000L, debtLabel = "دين عنده", paymentLabel = "دفع لي"))
        assertTrue(sheet.contains("SUM("), "unchanged when nothing is cancelled")
    }
}
