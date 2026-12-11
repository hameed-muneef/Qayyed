package app.qayyid.export

import app.qayyid.domain.Side
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A whole amount is shown with no decimal part at all, and an amount with a real fraction keeps the currency's two
 * digits. Excel decides that from the cell's number format, not from the text in the cell, so the format is chosen from
 * the value — and this test reads it back out of the file. A single column-wide format would print "12,000." or drop a
 * digit that matters, and a screenshot would not prove either way.
 */
class XlsxWholeAmountFormatTest {
    private fun unzip(b: ByteArray): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(b)).use { z ->
            while (true) { val e = z.nextEntry ?: break; m[e.name] = String(z.readBytes(), Charsets.UTF_8) }
        }
        return m
    }

    /** The style index a cell carries, found by the figure in it: the same value never appears twice in this sheet. */
    private fun styleOfFigure(sheet: String, figure: String): Int {
        val c = Regex("""<c r="[A-Z]+\d+" s="(\d+)"><v>${Regex.escape(figure)}</v></c>""").find(sheet)
            ?: error("no numeric cell carries $figure")
        return c.groupValues[1].toInt()
    }

    /** The format code a style resolves to, read from styles.xml: cellXfs position, then the numFmt with that id. */
    private fun formatOf(styles: String, style: Int): String {
        // Every <xf> in document order, including the ones that carry a child alignment element.
        val xfs = Regex("""<xf [^>]*>""").findAll(styles.substringAfter("<cellXfs").substringBefore("</cellXfs>")).map { it.value }.toList()
        val id = Regex("""numFmtId="(\d+)"""").find(xfs[style])?.groupValues?.get(1)?.toInt() ?: error("style $style has no numFmtId")
        // A style with no numFmt entry is Excel's General format, which prints a whole number without a decimal point.
        return Regex("""<numFmt numFmtId="$id" formatCode="([^"]+)"""").find(styles)?.groupValues?.get(1) ?: ""
    }

    @Test fun aWholeAmountCarriesAFormatWithNoDecimalPart() {
        val rows = listOf(
            XlsxStatement.Row("2026-01-01", "D-000001", "دين عنده", 1_200_000, 1_200_000), // 12,000
            XlsxStatement.Row("2026-01-02", "D-000002", "دين عنده", 1_200_050, 2_400_050), // 12,000.50
        )
        val parts = unzip(XlsxStatement.build(null, "علي", "العميل", "ريال يمني", "YER", "2026-11-29", "باقي الدين عنده", rows, 2_400_050))
        val sheet = parts.getValue("xl/worksheets/sheet1.xml")
        val styles = parts.getValue("xl/styles.xml")

        val whole = formatOf(styles, styleOfFigure(sheet, "12000"))
        assertEquals("#,##0", whole, "a whole amount is shown with no decimal part")
        assertFalse(whole.contains('.'), "and its format carries no decimal point at all: '#,##0.##' would print a trailing point")

        assertEquals("#,##0.00", formatOf(styles, styleOfFigure(sheet, "12000.50")), "a real fraction keeps both digits")
        assertTrue(sheet.contains("<v>12000</v>"), "the whole amount is still a number cell")
        assertTrue(sheet.contains("<v>12000.50</v>"), "and so is the fractional one")
    }

    @Test fun theTotalRowFollowsTheSameRule() {
        val rows = listOf(XlsxStatement.Row("2026-01-01", "D-000001", "دين عنده", 1_200_000, 1_200_000))
        val parts = unzip(XlsxStatement.build(null, "علي", "العميل", "ريال يمني", "YER", "2026-11-29", "باقي الدين عنده", rows, 1_200_000))
        val sheet = parts.getValue("xl/worksheets/sheet1.xml")
        val styles = parts.getValue("xl/styles.xml")
        // Every figure in this sheet is whole, so no cell may resolve to a format with a decimal part.
        val styled = Regex("""<c r="[A-Z]+\d+" s="(\d+)"><v>-?\d+(?:\.\d+)?</v></c>""").findAll(sheet).map { it.groupValues[1].toInt() }.toSet()
        assertTrue(styled.isNotEmpty(), "the sheet has numeric cells")
        for (s in styled) assertFalse(formatOf(styles, s).contains('.'), "style $s prints a decimal part on a whole amount")
    }

    private fun rowsOf(sheet: String): List<String> =
        Regex("""<row[^>]*>(.*?)</row>""").findAll(sheet).map { it.groupValues[1] }.toList()

    private fun moneyCells(row: String, styles: String): List<String> =
        Regex("""<c r="[A-Z]+\d+"[^>]*>.*?</c>""").findAll(row).filter { c ->
            val st = Regex("""s="(\d+)"""").find(c.value)?.groupValues?.get(1)?.toInt()
            st != null && formatOf(styles, st).startsWith("#,##0")
        }.map { it.value }.toList()

    @Test fun everyMoneyCellIsANumberAndNoMoneyCellHidesTextBehindAFormat() {
        val rows = listOf(
            XlsxStatement.Row("2026-01-01", "D-000001", "دين عنده", 1_200_000, 1_200_000),
            XlsxStatement.Row("2026-01-02", "P-000002", "دفع لي", -200_000, 1_000_000),
        )
        val parts = unzip(XlsxStatement.build(null, "علي", "العميل", "ريال يمني", "YER", "2026-11-29",
            Unsigned.CUSTOMER_OWED_SUMMARY, rows, 1_000_000, openingMinor = 300_000,
            periodLine = "الفترة: 1/1/2026 - 31/1/2026", walletMinor = 500_000))
        val sheet = parts.getValue("xl/worksheets/sheet1.xml")
        val styles = parts.getValue("xl/styles.xml")

        val all = rowsOf(sheet).flatMap { moneyCells(it, styles) }
        assertTrue(all.size >= 6, "the sheet carries money cells")
        for (cell in all) {
            assertFalse(cell.contains("t=\""), "a money cell must not be text: $cell")
            assertTrue(cell.contains("<v>"), "a money cell must hold a number: $cell")
        }

        // The labelled lines, not only the data rows: the opening line, the two column totals, and both bottom lines.
        val bottomLabels = StatementTotals.bottom(1_000_000, 500_000, Side.RECEIVABLE).map { it.label }
        val labelled = listOf(StatementCsv.OPENING_LABEL, "إجمالي دين", "إجمالي دفع") + bottomLabels
        for (label in labelled) {
            // The last row that carries the label: the bottom line's label is also the header of the balance column, and
            // a header row holds no figure.
            val row = rowsOf(sheet).lastOrNull { it.contains(label) } ?: error("no row carries $label")
            assertTrue(moneyCells(row, styles).isNotEmpty(), "the $label row carries a money cell")
        }
    }
}
