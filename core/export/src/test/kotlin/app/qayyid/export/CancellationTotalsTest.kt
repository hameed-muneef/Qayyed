package app.qayyid.export

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The arithmetic a reader can do on the page:
 *
 *     opening + إجمالي دين - إجمالي دفعة - إلغاء دين + إلغاء دفعة = the closing figure
 *
 * A cancelled debt still stands on its own row, so it is inside the debt total, and its cancellation line takes it back
 * out (subtracted). A cancelled payment is the mirror: it stays in the payment total and its line is added back. The
 * same two lines close the statement when the entry a cancellation undoes is dated before the period: then the entry is
 * only in the opening figure, and the cancellation line is the whole of the movement. Each line is printed only when the
 * statement holds one of that kind, so a statement with no cancellation has neither.
 */
class CancellationTotalsTest {
    private val debtLabel = "دين عنده"
    private val payLabel = "دفع لي"

    private fun sheetOf(b: ByteArray): String {
        var out = ""
        ZipInputStream(ByteArrayInputStream(b)).use { z -> while (true) { val e = z.nextEntry ?: break; val t = String(z.readBytes(), Charsets.UTF_8); if (e.name == "xl/worksheets/sheet1.xml") out = t } }
        return out
    }

    private fun build(rows: List<XlsxStatement.Row>, opening: Long, closing: Long): String =
        sheetOf(
            XlsxStatement.build(
                null, "علي", "العميل", "ريال يمني", "2026-11-29", Unsigned.BALANCE_COLUMN, rows, closing,
                openingMinor = opening, periodLine = "من 1/1 إلى 31/1", debtLabel = debtLabel, paymentLabel = payLabel,
            )
        )

    private fun rowXml(sheet: String, ref: String): String? =
        Regex("<row [^>]*>.*?</row>", RegexOption.DOT_MATCHES_ALL).findAll(sheet).map { it.value }.singleOrNull { it.contains(ref) }

    private fun cell(row: String, col: String): String =
        Regex("""<c r="$col\d+"[^>]*>(?:<v>([^<]*)</v>|<is><t[^>]*>([^<]*)</t></is>)""").find(row)!!.let { it.groupValues[1] + it.groupValues[2] }

    /** A cell's figure in minor units; a line the statement did not print counts as zero. */
    private fun figure(sheet: String, label: String, col: String): Long {
        val r = rowXml(sheet, ">$label<") ?: return 0L
        val t = cell(r, col)
        return if (t.isBlank()) 0L else t.replace(",", "").toBigDecimal().movePointRight(2).toLong()
    }

    private fun opening(sheet: String) = figure(sheet, StatementCsv.OPENING_LABEL, "B")
    private fun debts(sheet: String) = figure(sheet, "إجمالي $debtLabel", "E")
    private fun pays(sheet: String) = figure(sheet, "إجمالي $payLabel", "D")
    private fun offDebts(sheet: String) = figure(sheet, Unsigned.CANCEL_DEBT_TOTAL, "H")
    private fun offPays(sheet: String) = figure(sheet, Unsigned.CANCEL_PAYMENT_TOTAL, "H")
    private fun closing(sheet: String) = figure(sheet, Unsigned.CUSTOMER_OWED_SUMMARY, "F")

    private fun assertCloses(sheet: String) {
        assertEquals(
            closing(sheet), opening(sheet) + debts(sheet) - pays(sheet) - offDebts(sheet) + offPays(sheet),
            "opening + debts - payments - إلغاء دين + إلغاء دفعة must reach the closing figure: opening ${opening(sheet)}, " +
                "debts ${debts(sheet)}, payments ${pays(sheet)}, إلغاء دين ${offDebts(sheet)}, إلغاء دفعة ${offPays(sheet)}, closing ${closing(sheet)}",
        )
    }

    // 70.00 entered by mistake and cancelled, 30.00 real, 10.00 paid. The book ends at 20.00.
    private val debtCancelled = listOf(
        XlsxStatement.Row("2026-01-01", "D-1", "دين عنده - ملغى", 7_000L, 7_000L),
        XlsxStatement.Row("2026-01-02", "X-2", "إلغاء قيد: دين 1/1", -7_000L, 0L, cancel = true),
        XlsxStatement.Row("2026-01-03", "D-3", "دين عنده", 3_000L, 3_000L),
        XlsxStatement.Row("2026-01-04", "P-4", "دفع لي", -1_000L, 2_000L),
    )

    @Test fun aCancelledDebtIsSubtractedFromTheDebtsTotal() {
        val sheet = build(debtCancelled, 0L, 2_000L)
        assertEquals(100_00L, debts(sheet), "the whole debt column, the cancelled row included")
        assertEquals(10_00L, pays(sheet))
        assertEquals(70_00L, offDebts(sheet))
        assertEquals(0L, offPays(sheet), "no payment was cancelled, so that line is absent")
        assertEquals(20_00L, closing(sheet))
        assertCloses(sheet)
    }

    @Test fun aCancelledPaymentIsAddedBackToThePaymentsTotal() {
        val rows = listOf(
            XlsxStatement.Row("2026-01-01", "D-1", "دين عنده", 10_000L, 10_000L),
            XlsxStatement.Row("2026-01-02", "P-2", "دفع لي - ملغى", -2_500L, 7_500L),
            XlsxStatement.Row("2026-01-03", "X-3", "إلغاء قيد: دفعة 2/1", 2_500L, 10_000L, cancel = true),
        )
        val sheet = build(rows, 0L, 10_000L)
        assertEquals(100_00L, debts(sheet))
        assertEquals(25_00L, pays(sheet), "the cancelled payment is still in the payment column")
        assertEquals(25_00L, offPays(sheet))
        assertEquals(0L, offDebts(sheet))
        assertEquals(100_00L, closing(sheet))
        assertCloses(sheet)
    }

    @Test fun bothKindsInOneStatementCloseItTogether() {
        val rows = listOf(
            XlsxStatement.Row("2026-01-01", "D-1", "دين عنده - ملغى", 7_000L, 7_000L),
            XlsxStatement.Row("2026-01-02", "X-2", "إلغاء قيد: دين 1/1", -7_000L, 0L, cancel = true),
            XlsxStatement.Row("2026-01-03", "P-3", "دفع لي - ملغى", -2_500L, -2_500L),
            XlsxStatement.Row("2026-01-04", "X-4", "إلغاء قيد: دفعة 3/1", 2_500L, 0L, cancel = true),
            XlsxStatement.Row("2026-01-05", "D-5", "دين عنده", 3_000L, 3_000L),
        )
        val sheet = build(rows, 0L, 3_000L)
        assertEquals(70_00L + 30_00L, debts(sheet))
        assertEquals(25_00L, pays(sheet))
        assertEquals(70_00L, offDebts(sheet))
        assertEquals(25_00L, offPays(sheet))
        assertEquals(30_00L, closing(sheet))
        assertCloses(sheet)
    }

    @Test fun aCancelledDebtWhoseTargetIsBeforeThePeriodClosesTheStatement() {
        // The 70.00 debt is only in the opening figure; the statement holds its cancellation and nothing else.
        val rows = listOf(XlsxStatement.Row("2026-02-01", "X-1", "إلغاء قيد: دين 1/1", -7_000L, 3_000L, cancel = true))
        val sheet = build(rows, 10_000L, 3_000L)
        assertEquals(100_00L, opening(sheet))
        assertEquals(0L, debts(sheet))
        assertEquals(0L, pays(sheet))
        assertEquals(70_00L, offDebts(sheet))
        assertEquals(30_00L, closing(sheet))
        assertCloses(sheet)
    }

    @Test fun aCancelledPaymentWhoseTargetIsBeforeThePeriodClosesTheStatement() {
        val rows = listOf(XlsxStatement.Row("2026-02-01", "X-1", "إلغاء قيد: دفعة 1/1", 2_500L, 12_500L, cancel = true))
        val sheet = build(rows, 10_000L, 12_500L)
        assertEquals(0L, debts(sheet))
        assertEquals(0L, pays(sheet))
        assertEquals(25_00L, offPays(sheet))
        assertEquals(125_00L, closing(sheet))
        assertCloses(sheet)
    }
}
