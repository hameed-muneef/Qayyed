package app.qayyid.export

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class XlsxStatementTest {
    private fun unzip(b: ByteArray): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(b)).use { z -> while (true) { val e = z.nextEntry ?: break; m[e.name] = String(z.readBytes(), Charsets.UTF_8) } }
        return m
    }

    @Test fun everyPartIsWellFormedXmlAndAmountsAreNumbers() {
        val rows = listOf(
            XlsxStatement.Row("2026-01-01", "D-000001", "دين عنده", 123_456_789, 123_456_789),
            XlsxStatement.Row("2026-01-02", "P-000002", "دفع لي", -2_500, 123_454_289),
        )
        val bytes = XlsxStatement.build("بقالة <الأمل> & \"شركاه\"", "علي", "العميل", "ريال يمني", "2026-11-29", "الدين باقي عنده", rows, 123_454_289)
        assertEquals('P', bytes[0].toInt().toChar()); assertEquals('K', bytes[1].toInt().toChar())
        val parts = unzip(bytes)
        assertEquals(setOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/styles.xml", "xl/worksheets/sheet1.xml"), parts.keys) // no picture given: no drawing parts
        val db = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        for ((_, x) in parts) db.parse(ByteArrayInputStream(x.toByteArray(Charsets.UTF_8))) // throws if not well formed
        val sheet = parts.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("rightToLeft=\"1\""))
        assertTrue(sheet.contains("<v>1234567.89</v>"), "amount must be a plain number cell")
        assertTrue(sheet.contains("<v>25.00</v>"), "a payment sits in the payment column as a positive number")
        assertTrue(sheet.contains("بقالة &lt;الأمل&gt; &amp; &quot;شركاه&quot;"))
        assertTrue(sheet.contains("state=\"frozen\"") && sheet.contains("ySplit=\"7\""), "header row must be frozen")
        assertTrue(sheet.contains("fitToPage"))
        assertTrue(sheet.contains("كشف حساب") && sheet.contains("تاريخ الإنشاء") && sheet.contains("الرقم"))
    }

    /** Every cell ref must name the row it sits in (it used to be one row behind, starting at A0). */
    @Test fun cellRefsMatchTheirRows() {
        for (shop in listOf<String?>("محل", null)) for (period in listOf<String?>("من 2026-01-01 إلى 2026-02-01", null)) {
            val rows = listOf(XlsxStatement.Row("2026-01-02", "D-000001", "دين عنده", 1000, 1000))
            val sheet = unzip(XlsxStatement.build(shop, "علي", "العميل", "ريال", "2026-11-29", "باقي", rows, 1000, openingMinor = 0, periodLine = period)).getValue("xl/worksheets/sheet1.xml")
            val rowRe = Regex("""<row r="(\d+)"[^>]*>(.*?)</row>""")
            var last = 0
            for (m in rowRe.findAll(sheet)) {
                val n = m.groupValues[1].toInt()
                assertTrue(n > last, "row numbers must grow"); last = n
                val refs = Regex("""<c r="([A-Z]+)(\d+)"""").findAll(m.groupValues[2]).toList()
                assertTrue(refs.isNotEmpty())
                for (c in refs) assertEquals(n, c.groupValues[2].toInt(), "cell ${c.value} in row $n")
            }
            assertTrue(!sheet.contains("r=\"A0\""))
            val pane = Regex("""ySplit="(\d+)"""").find(sheet)!!.groupValues[1].toInt()
            assertTrue(Regex("""<row r="$pane"[^>]*><c r="A$pane" s="2"""").containsMatchIn(sheet)) // the frozen row is the column-title row
        }
    }
    @Test fun textIsNeverAFormula() {
        val bytes = XlsxStatement.build(null, "=HYPERLINK(\"x\")", "العميل", "ريال يمني", "2026-11-29", "الدين باقي عنده", emptyList(), 0)
        val sheet = unzip(bytes).getValue("xl/worksheets/sheet1.xml")
        // the only formulas are the three in the total row; the hostile text is an inline string
        assertEquals(3, Regex("<f>").findAll(sheet).count())
        assertTrue(!sheet.contains("<f>=HYPERLINK") && !sheet.contains("<f>HYPERLINK"))
        assertTrue(sheet.contains("t=\"inlineStr\""))
    }

    @Test fun illegalControlCharactersAreDropped() {
        assertEquals("ab", XlsxStatement.esc("a\u0000b"))
    }

    @Test fun periodStatementShowsTheOpeningBalanceAndThePeriodLine() {
        val rows = listOf(XlsxStatement.Row("2026-02-01", "D-000002", "دين عنده", 1_000, 6_000))
        val bytes = XlsxStatement.build(null, "علي", "العميل", "ريال يمني", "2026-11-29", "الدين باقي عنده", rows, 6_000,
            openingMinor = 5_000, periodLine = "من 2026-02-01 إلى 2026-02-28")
        val sheet = unzip(bytes).getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("من 2026-02-01 إلى 2026-02-28"))
        assertTrue(sheet.contains("<v>50.00</v>"), "opening balance is a number cell")
        assertTrue(sheet.contains("ySplit=\"8\""), "the period line moves the frozen header down by one; the opening row is inside the table")
        // the opening row is the first row of the table, in the running-balance column, with no movement amount
        assertTrue(Regex("""<c r="C9"[^>]*><is><t xml:space="preserve">رصيد سابق</t>""").containsMatchIn(sheet), sheet)
        assertTrue(Regex("""<c r="F9" s="3"><v>50.00</v></c>""").containsMatchIn(sheet), "the carried balance sits in the balance column")
        // an empty cell is written as an empty string; what must not appear is a number in the debt or payment column
        assertTrue(!sheet.contains("<c r=\"D9\" s=\"3\"") && !sheet.contains("<c r=\"E9\" s=\"3\""), "the opening row is not a debt and not a payment")
    }

    @Test fun totalRowHasRealFormulasAndTheSheetHasFilterPictureAndNumberFormat() {
        val rows = listOf(
            XlsxStatement.Row("2026-01-01", "D-000001", "دين عنده", 10_000, 10_000),
            XlsxStatement.Row("2026-01-02", "P-000002", "دفع لي", -2_500, 7_500),
        )
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
        val parts = unzip(XlsxStatement.build("محل", "علي", "العميل", "ريال", "2026-11-29", "الدين باقي عنده", rows, 7_500, partyPhone = "771234567", debtLabel = "دين عنده", paymentLabel = "دفع لي", logoPng = png))
        val sheet = parts.getValue("xl/worksheets/sheet1.xml")
        // header row 7, data 8-9, debts total row 10, payments total row 11, net row 12 (no period: no opening row)
        assertTrue(sheet.contains("<f>SUM(D8:D9)</f>") && sheet.contains("<f>SUM(E8:E9)</f>"), "payments and debts are SUM formulas")
        assertTrue(sheet.contains("<f>0+E10-D11</f>"), "net is a formula")
        assertTrue(sheet.contains("<autoFilter ref=\"A7:F9\"/>"))
        assertTrue(sheet.contains("<drawing r:id=\"rId1\"/>"))
        assertTrue(parts.keys.containsAll(listOf("xl/drawings/drawing1.xml", "xl/drawings/_rels/drawing1.xml.rels", "xl/worksheets/_rels/sheet1.xml.rels")))
        assertTrue(parts.getValue("xl/styles.xml").contains("#,##0.00"))
        assertTrue(sheet.contains("771234567"))
        assertTrue(sheet.contains("إجمالي دين عنده") && sheet.contains("إجمالي دفع لي") && sheet.contains("الدين باقي عنده") && !sheet.contains("|"), "each total has its own label")
        assertTrue(sheet.contains("descr=") || parts.getValue("xl/drawings/drawing1.xml").contains("descr="), "logo has alt text")
        assertTrue(sheet.contains("<v>100.00</v>") && sheet.contains("<v>25.00</v>") && sheet.contains("<v>75.00</v>"))
    }

    @Test fun periodOpeningBalanceIsTheFirstRowOfTheTable() {
        val rows = listOf(XlsxStatement.Row("2026-02-01", "D-000002", "دين عنده", 1_000, 6_000))
        val sheet = unzip(XlsxStatement.build(null, "علي", "العميل", "ريال", "2026-11-29", "باقي", rows, 6_000, openingMinor = 5_000, openingDate = "2026-02-01", periodLine = "x")).getValue("xl/worksheets/sheet1.xml")
        // title 1, shop 2, date 3, party 4, currency 5, period 6, blank 7, header 8, opening 9, data 10
        assertTrue(sheet.contains("<c r=\"A9\"") && sheet.contains("<c r=\"F9\""), "the opening row is the first data row")
        assertTrue(sheet.contains("<autoFilter ref=\"A8:F10\"/>"), "the filter range starts at the column-title row and covers the opening row")
        assertTrue(sheet.contains("<mergeCell ref=\"A6:C6\"/>"))
        // net = the opening row's own balance cell + period debts - period payments; the opening row is not summed as a debt
        assertTrue(sheet.contains("<f>F9+E11-D12</f>") && sheet.contains("رصيد سابق"))
        assertTrue(sheet.contains("<f>SUM(E10:E10)</f>") && sheet.contains("<f>SUM(D10:D10)</f>"), "the SUM range starts at the first period row")
        assertTrue(sheet.contains(">تاريخ الإنشاء<") && sheet.contains(">2026-11-29<"))
        assertTrue(sheet.none { it in '\u2066'..'\u2069' || it in '\u202A'..'\u202E' || it == '\u200E' || it == '\u200F' }, "Excel shows bidi controls as boxes")
    }

    @Test fun emptyStatementNeverWritesAReversedRange() {
        val sheet = unzip(XlsxStatement.build(null, "علي", "العميل", "ريال", "2026-11-29", "باقي", emptyList(), 0, debtLabel = "د", paymentLabel = "ع")).getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("<f>SUM(E7:E7)</f>") && sheet.contains("<f>SUM(D7:D7)</f>"), sheet)
    }

    @Test fun noBidiControlsInAnySheetStringEvenWithPhoneAndPeriod() {
        val parts = unzip(XlsxStatement.build("محل", "علي", "العميل", "ريال", "2026-11-29", "باقي", emptyList(), 0, partyPhone = "0501234567", periodLine = "من 2026-01-01 إلى 2026-01-31"))
        for ((name, x) in parts) assertTrue(x.none { it in '\u2066'..'\u2069' }, name)
    }

    /** A phone number with spaces or a leading + must keep its order in the RTL sheet without bidi control characters: its cell reads left-to-right. */
    @Test fun phoneAndDateCellsReadLeftToRight() {
        val parts = unzip(XlsxStatement.build("محل", "علي", "العميل", "ريال", "2026-11-29", "الدين باقي عنده", emptyList(), 0, partyPhone = "+967 77 123 4567"))
        val sheet = parts.getValue("xl/worksheets/sheet1.xml")
        assertTrue(Regex("""<c r="E4" s="10" t="inlineStr"><is><t xml:space="preserve">\+967 77 123 4567</t>""").containsMatchIn(sheet))
        assertTrue(Regex("""<c r="B3" s="10" """).containsMatchIn(sheet))
        val styles = parts.getValue("xl/styles.xml")
        assertTrue(styles.contains("""<cellXfs count="11">""") && styles.contains("""readingOrder="1""""))
    }
}
