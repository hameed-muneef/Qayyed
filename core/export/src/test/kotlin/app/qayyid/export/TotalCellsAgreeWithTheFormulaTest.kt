package app.qayyid.export

import java.io.ByteArrayInputStream
import java.math.BigDecimal
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The cached value beside every column total must equal what the formula over the written cells produces.
 *
 * Excel shows the cached value until it recalculates, and a reader that never recalculates (a viewer, a preview, our own
 * reader) shows it forever. A cancellation row writes nothing in the debts or the payments column, so a cached total that
 * summed every row counted a figure the column does not show: a cancelled debt of 70 beside one 10 payment gave a
 * payments total of 80.00. The formula was right the whole time; only the cached number was wrong.
 */
class TotalCellsAgreeWithTheFormulaTest {
    private val debtLabel = "دين عنده"
    private val payLabel = "دفع لي"

    private fun sheetOf(b: ByteArray): String {
        var out = ""
        ZipInputStream(ByteArrayInputStream(b)).use { z -> while (true) { val e = z.nextEntry ?: break; val t = String(z.readBytes(), Charsets.UTF_8); if (e.name == "xl/worksheets/sheet1.xml") out = t } }
        return out
    }

    private fun rowsOf(sheet: String): List<String> =
        Regex("<row [^>]*>.*?</row>", RegexOption.DOT_MATCHES_ALL).findAll(sheet).map { it.value }.toList()

    private fun rowWith(sheet: String, label: String): String =
        rowsOf(sheet).singleOrNull { it.contains(">$label<") } ?: error("no row for \"$label\"")

    /** A cell's text: the cached value after a formula, the plain value, or an empty text cell. */
    private fun value(row: String, col: String): String? =
        Regex("""<c r="$col\d+"[^>]*>(?:<f>[^<]*</f>)?(?:<v>([^<]*)</v>|<is><t[^>]*>([^<]*)</t></is>)""").find(row)
            ?.let { it.groupValues[1] + it.groupValues[2] }

    private fun formula(row: String, col: String): String =
        Regex("""<c r="$col\d+"[^>]*><f>([^<]*)</f>""").find(row)?.groupValues?.get(1) ?: error("no formula in column $col")

    /** What the formula would produce: the values of the cells it covers, an empty cell counting nothing. */
    private fun sumOfTheCellsItCovers(sheet: String, col: String, f: String): BigDecimal {
        val m = Regex("""SUM\($col(\d+):$col(\d+)\)""").find(f) ?: error("not a SUM over one column: $f")
        var total = BigDecimal.ZERO
        for (r in m.groupValues[1].toInt()..m.groupValues[2].toInt()) {
            val row = rowsOf(sheet).singleOrNull { it.startsWith("<row r=\"$r\"") } ?: continue
            val t = value(row, col) ?: continue
            if (t.isNotBlank()) total = total.add(BigDecimal(t.replace(",", "")))
        }
        return total
    }

    private fun bothTotalsAgreeWithTheirCells(sheet: String) {
        for ((label, col) in listOf("إجمالي $debtLabel" to "E", "إجمالي $payLabel" to "D")) {
            val row = rowWith(sheet, label)
            val cached = value(row, col) ?: error("no cached value for \"$label\"")
            val f = formula(row, col)
            val sum = sumOfTheCellsItCovers(sheet, col, f)
            // Compared as numbers: the cell holds 100 and the sum is 100, whatever shape each is printed in.
            assertEquals(0, sum.compareTo(BigDecimal(cached.replace(",", ""))), "\"$label\": the cached value must equal what $f produces over the cells it covers (sum $sum, cached $cached)")
        }
    }

    // 70 entered by mistake and cancelled, 30 real, 10 paid.
    private val debtCancelled = listOf(
        XlsxStatement.Row("2026-01-01", "D-1", "دين عنده - ملغى", 7_000L, 7_000L),
        XlsxStatement.Row("2026-01-02", "X-2", "إلغاء قيد: دين 1/1/2026", -7_000L, 0L, cancel = true),
        XlsxStatement.Row("2026-01-03", "D-3", "دين عنده", 3_000L, 3_000L),
        XlsxStatement.Row("2026-01-04", "P-4", "دفع لي", -1_000L, 2_000L),
    )
    private val paymentCancelled = listOf(
        XlsxStatement.Row("2026-01-01", "D-1", "دين عنده", 10_000L, 10_000L),
        XlsxStatement.Row("2026-01-02", "P-2", "دفع لي - ملغى", -2_500L, 7_500L),
        XlsxStatement.Row("2026-01-03", "X-3", "إلغاء قيد: دفعة 2/1/2026", 2_500L, 10_000L, cancel = true),
    )
    private val bothCancelled = listOf(
        XlsxStatement.Row("2026-01-01", "D-1", "دين عنده - ملغى", 7_000L, 7_000L),
        XlsxStatement.Row("2026-01-02", "X-2", "إلغاء قيد: دين 1/1/2026", -7_000L, 0L, cancel = true),
        XlsxStatement.Row("2026-01-03", "P-3", "دفع لي - ملغى", -2_500L, -2_500L),
        XlsxStatement.Row("2026-01-04", "X-4", "إلغاء قيد: دفعة 3/1/2026", 2_500L, 0L, cancel = true),
        XlsxStatement.Row("2026-01-05", "D-5", "دين عنده", 3_000L, 3_000L),
    )

    private fun build(rows: List<XlsxStatement.Row>, opening: Long, closing: Long, period: String? = null): String =
        sheetOf(XlsxStatement.build(null, "علي", "العميل", "ريال يمني", "YER", "2026-11-29", Unsigned.ROW_BALANCE_COLUMN, rows, closing,
            openingMinor = opening, periodLine = period, debtLabel = debtLabel, paymentLabel = payLabel))

    @Test fun aCancelledDebtIsInNeitherColumnAndNeitherTotal() {
        val sheet = build(debtCancelled, 0L, 2_000L)
        bothTotalsAgreeWithTheirCells(sheet)
        assertEquals("100", value(rowWith(sheet, "إجمالي $debtLabel"), "E"))
        assertEquals("10", value(rowWith(sheet, "إجمالي $payLabel"), "D"))
    }

    @Test fun aCancelledPaymentIsInNeitherColumnAndNeitherTotal() {
        val sheet = build(paymentCancelled, 0L, 10_000L)
        bothTotalsAgreeWithTheirCells(sheet)
        assertEquals("100", value(rowWith(sheet, "إجمالي $debtLabel"), "E"))
        assertEquals("25", value(rowWith(sheet, "إجمالي $payLabel"), "D"))
    }

    @Test fun bothKindsCancelledAtOnceAgreeWithTheirColumns() {
        val sheet = build(bothCancelled, 0L, 3_000L)
        bothTotalsAgreeWithTheirCells(sheet)
        assertEquals("100", value(rowWith(sheet, "إجمالي $debtLabel"), "E"))
        assertEquals("25", value(rowWith(sheet, "إجمالي $payLabel"), "D"))
    }

    @Test fun aCancellationWhoseTargetIsBeforeThePeriodAgreesWithItsColumn() {
        val sheet = build(
            listOf(XlsxStatement.Row("2026-02-01", "X-1", "إلغاء قيد: دين 1/1/2026", -7_000L, 3_000L, cancel = true)),
            10_000L, 3_000L, period = "من 1/1/2026 إلى 31/1/2026",
        )
        bothTotalsAgreeWithTheirCells(sheet)
        assertEquals("0", value(rowWith(sheet, "إجمالي $debtLabel"), "E"))
        assertEquals("0", value(rowWith(sheet, "إجمالي $payLabel"), "D"))
    }

    @Test fun aCancelledPaymentWhoseTargetIsBeforeThePeriodAgreesWithItsColumn() {
        val sheet = build(
            listOf(XlsxStatement.Row("2026-02-01", "X-1", "إلغاء قيد: دفعة 1/1/2026", 2_500L, 12_500L, cancel = true)),
            10_000L, 12_500L, period = "من 1/1/2026 إلى 31/1/2026",
        )
        bothTotalsAgreeWithTheirCells(sheet)
        assertEquals("0", value(rowWith(sheet, "إجمالي $debtLabel"), "E"))
        assertEquals("0", value(rowWith(sheet, "إجمالي $payLabel"), "D"))
    }

    @Test fun theCombinedFileAgreesCurrencyByCurrency() {
        val sheet = sheetOf(
            XlsxStatement.buildCombined(
                null, "علي", "العميل", "2026-11-29", Unsigned.ROW_BALANCE_COLUMN,
                listOf(
                    XlsxStatement.CurrencySection("YER", "ريال يمني", 0L, bothCancelled, 3_000L),
                    XlsxStatement.CurrencySection("SAR", "ريال سعودي", 0L,
                        listOf(
                            XlsxStatement.Row("2026-01-01", "D-9", "دين عنده - ملغى", 4_000L, 4_000L),
                            XlsxStatement.Row("2026-01-02", "X-9", "إلغاء قيد: دين 1/1/2026", -4_000L, 0L, cancel = true),
                            XlsxStatement.Row("2026-01-03", "P-9", "دفع لي", -1_000L, 3_000L),
                        ), 3_000L),
                ),
                debtLabel = debtLabel, paymentLabel = payLabel,
            )
        )
        assertEquals(2, rowsOf(sheet).count { it.contains(">إجمالي $debtLabel<") }, "one debts total per currency")
        for (row in rowsOf(sheet).filter { it.contains(">إجمالي $debtLabel<") || it.contains(">إجمالي $payLabel<") }) {
            val col = if (row.contains(">إجمالي $debtLabel<")) "E" else "D"
            val cached = value(row, col) ?: error("no cached value in a combined total row")
            val sum = sumOfTheCellsItCovers(sheet, col, formula(row, col))
            assertEquals(0, sum.compareTo(BigDecimal(cached.replace(",", ""))), "combined: the cached total must match its column (sum $sum, cached $cached)")
        }
    }
}
