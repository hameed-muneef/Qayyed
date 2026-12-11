package app.qayyid.export

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
        val bytes = XlsxStatement.build("بقالة <الأمل> & \"شركاه\"", "علي", "العميل", "ريال يمني", "YER", "2026-11-29", "باقي الدين عنده", rows, 123_454_289)
        assertEquals('P', bytes[0].toInt().toChar()); assertEquals('K', bytes[1].toInt().toChar())
        val parts = unzip(bytes)
        assertEquals(setOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/styles.xml", "xl/worksheets/sheet1.xml"), parts.keys) // no picture given: no drawing parts
        val db = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        for ((_, x) in parts) db.parse(ByteArrayInputStream(x.toByteArray(Charsets.UTF_8))) // throws if not well formed
        val sheet = parts.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("rightToLeft=\"1\""))
        assertTrue(sheet.contains("<v>1234567.89</v>"), "amount must be a plain number cell")
        assertTrue(sheet.contains("<v>25</v>"), "a payment sits in the payment column as a positive number")
        assertTrue(sheet.contains("بقالة &lt;الأمل&gt; &amp; &quot;شركاه&quot;"))
        assertTrue(sheet.contains("state=\"frozen\"") && sheet.contains("ySplit=\"7\""), "header row must be frozen")
        assertTrue(sheet.contains("fitToPage"))
        assertTrue(sheet.contains("كشف حساب") && sheet.contains("تاريخ الإنشاء") && sheet.contains("الرقم"))
    }

    @Test fun aCustomerHoldingMoneyGetsAWalletRowAndNoMinusInTheBottomBlock() {
        val rows = listOf(
            XlsxStatement.Row("2026-01-01", "D-000001", "دين عنده", 10_000, 10_000),
            XlsxStatement.Row("2026-01-02", "P-000002", "دفع لي", -15_000, -5_000),
        )
        val sheet = unzip(XlsxStatement.build(null, "علي", "العميل", "ريال يمني", "YER", "2026-11-29", "باقي الدين عنده", rows, -5_000, walletMinor = 5_000))
            .getValue("xl/worksheets/sheet1.xml")
        assertEquals(1, Regex(StatementCsv.WALLET_LABEL).findAll(sheet).count(), "one wallet line, on the sheet")
        assertEquals(2, Regex("باقي الدين عنده").findAll(sheet).count(), "the column header and one remaining line, no more")
        assertTrue(sheet.contains("<v>0</v>"), "what he owes is the net plus the wallet, and it is not negative")
        // The wallet line is the row that carries the wallet word: the figure must be in that row, and in no other.
        val walletRow = rowsOf(sheet).single { it.contains(StatementCsv.WALLET_LABEL) }
        assertTrue(walletRow.contains("<v>50</v>"), "the wallet line carries the balance as a real number")
    }

    /** Every row of the sheet, so an assertion can name the row it is about instead of the whole sheet. */
    private fun rowsOf(sheet: String): List<String> =
        Regex("<row [^>]*>.*?</row>", RegexOption.DOT_MATCHES_ALL).findAll(sheet).map { it.value }.toList()

    @Test fun withoutAWalletTheBottomBlockIsUntouched() {
        val rows = listOf(
            XlsxStatement.Row("2026-01-01", "D-000001", "دين عنده", 10_000, 10_000),
            XlsxStatement.Row("2026-01-02", "P-000002", "دفع لي", -15_000, -5_000),
        )
        val sheet = unzip(XlsxStatement.build(null, "علي", "العميل", "ريال يمني", "YER", "2026-11-29", "باقي الدين عنده", rows, -5_000))
            .getValue("xl/worksheets/sheet1.xml")
        assertFalse(sheet.contains(StatementCsv.WALLET_LABEL), "no wallet line for a customer who holds nothing")
        // He paid more than he owed, so the one bottom line is a credit and it says so; the header keeps the column name.
        assertEquals(1, Regex("باقي الدين عنده").findAll(sheet).count(), "the column header only")
        assertEquals(1, Regex(Unsigned.CUSTOMER_CREDIT_SUMMARY).findAll(sheet).count(), "one credit line")
        val creditRow = rowsOf(sheet).single { it.contains(Unsigned.CUSTOMER_CREDIT_SUMMARY) }
        assertTrue(creditRow.contains("<v>50</v>"), "the figure is the amount, without a sign")
        assertFalse(sheet.contains("-50"), "no minus in the bottom block")
    }

    /** Every cell ref must name the row it sits in (it used to be one row behind, starting at A0). */
    @Test fun cellRefsMatchTheirRows() {
        for (shop in listOf<String?>("محل", null)) for (period in listOf<String?>("من 2026-01-01 إلى 2026-02-01", null)) {
            val rows = listOf(XlsxStatement.Row("2026-01-02", "D-000001", "دين عنده", 1000, 1000))
            val sheet = unzip(XlsxStatement.build(shop, "علي", "العميل", "ريال", "YER", "2026-11-29", "باقي", rows, 1000, openingMinor = 0, periodLine = period)).getValue("xl/worksheets/sheet1.xml")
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
        val bytes = XlsxStatement.build(null, "=HYPERLINK(\"x\")", "العميل", "ريال يمني", "YER", "2026-11-29", "باقي الدين عنده", emptyList(), 0)
        val sheet = unzip(bytes).getValue("xl/worksheets/sheet1.xml")
        // the only formulas are the three in the total row; the hostile text is an inline string
        assertEquals(2, Regex("<f>").findAll(sheet).count(), "the two SUM formulas and nothing else")
        assertTrue(!sheet.contains("<f>=HYPERLINK") && !sheet.contains("<f>HYPERLINK"))
        assertTrue(sheet.contains("t=\"inlineStr\""))
    }

    @Test fun illegalControlCharactersAreDropped() {
        assertEquals("ab", XlsxStatement.esc("a\u0000b"))
    }

    @Test fun periodStatementShowsTheOpeningBalanceAndThePeriodLine() {
        val rows = listOf(XlsxStatement.Row("2026-02-01", "D-000002", "دين عنده", 1_000, 6_000))
        val bytes = XlsxStatement.build(null, "علي", "العميل", "ريال يمني", "YER", "2026-11-29", "باقي الدين عنده", rows, 6_000,
            openingMinor = 5_000, periodLine = "من 2026-02-01 إلى 2026-02-28")
        val sheet = unzip(bytes).getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("من 2026-02-01 إلى 2026-02-28"))
        val openRow = rowsOf(sheet).single { it.contains(StatementCsv.OPENING_LABEL) }
        assertTrue(openRow.contains("<v>50</v>"), "opening balance is a number cell")
        assertEquals(1, rowsOf(sheet).count { it.contains("<v>50</v>") }, "and no other row carries it")
        assertTrue(sheet.contains("ySplit=\"9\""), "the period and opening rows move the frozen header down by two")
    }

    @Test fun totalRowHasRealFormulasAndTheSheetHasFilterPictureAndNumberFormat() {
        val rows = listOf(
            XlsxStatement.Row("2026-01-01", "D-000001", "دين عنده", 10_000, 10_000),
            XlsxStatement.Row("2026-01-02", "P-000002", "دفع لي", -2_500, 7_500),
        )
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
        val parts = unzip(XlsxStatement.build("محل", "علي", "العميل", "ريال", "YER", "2026-11-29", "باقي الدين عنده", rows, 7_500, partyPhone = "771234567", debtLabel = "دين عنده", paymentLabel = "دفع لي", logoPng = png))
        val sheet = parts.getValue("xl/worksheets/sheet1.xml")
        // header row 7, data 8-9, debts total row 10, payments total row 11, net row 12 (no period: no opening row)
        assertTrue(sheet.contains("<f>SUM(D8:D9)</f>") && sheet.contains("<f>SUM(E8:E9)</f>"), "payments and debts are SUM formulas")
        // The net line is a plain number now, not a formula: a formula cannot carry a word beside it, and the figure
        // must never be a signed net on a document the customer reads.
        val netRow = rowsOf(sheet).last { it.contains(Unsigned.CUSTOMER_OWED_SUMMARY) }
        assertTrue(netRow.contains("<v>75</v>"), "the bottom line is the amount as a number")
        assertTrue(sheet.contains("<autoFilter ref=\"A7:I9\"/>"), "the filter covers the balance-word and note columns, all nine")
        assertTrue(sheet.contains("<drawing r:id=\"rId1\"/>"))
        assertTrue(parts.keys.containsAll(listOf("xl/drawings/drawing1.xml", "xl/drawings/_rels/drawing1.xml.rels", "xl/worksheets/_rels/sheet1.xml.rels")))
        assertTrue(parts.getValue("xl/styles.xml").contains("formatCode=\"#,##0\""), "a whole amount carries a format with no decimal part")
        assertTrue(parts.getValue("xl/styles.xml").contains("formatCode=\"#,##0.00\""), "an amount with a real fraction keeps both digits")
        assertFalse(parts.getValue("xl/styles.xml").contains("#,##0.##"), "no format prints a trailing decimal point on a whole amount")
        assertTrue(sheet.contains("771234567"))
        assertTrue(sheet.contains("إجمالي دين عنده") && sheet.contains("إجمالي دفع لي") && sheet.contains("باقي الدين عنده") && !sheet.contains("|"), "each total has its own label")
        assertTrue(sheet.contains("descr=") || parts.getValue("xl/drawings/drawing1.xml").contains("descr="), "logo has alt text")
        // Each total in its own row: the debts total row holds 100.00, the payments total row 25.00, the net row 75.00.
        val debtsRow = rowsOf(sheet).single { it.contains("إجمالي دين عنده") }
        val paysRow = rowsOf(sheet).single { it.contains("إجمالي دفع لي") }
        assertTrue(debtsRow.contains("<v>100</v>"), "the debts total row")
        assertTrue(paysRow.contains("<v>25</v>"), "the payments total row")
        assertTrue(rowsOf(sheet).last { it.contains(Unsigned.CUSTOMER_OWED_SUMMARY) }.contains("<v>75</v>"), "the net row")
    }

    @Test fun periodOpeningBalanceSitsAboveTheHeaderOutsideTheFilter() {
        val rows = listOf(XlsxStatement.Row("2026-02-01", "D-000002", "دين عنده", 1_000, 6_000))
        val sheet = unzip(XlsxStatement.build(null, "علي", "العميل", "ريال", "YER", "2026-11-29", "باقي", rows, 6_000, openingMinor = 5_000, periodLine = "x")).getValue("xl/worksheets/sheet1.xml")
        // title 1, shop 2, date 3, party 4, currency 5, period 6, opening 7, blank 8, header 9, data 10
        assertTrue(sheet.contains("<c r=\"B7\"") && sheet.contains("<autoFilter ref=\"A9:I10\"/>"))
        assertTrue(sheet.contains("<mergeCell ref=\"A6:C6\"/>"))
        assertTrue(rowsOf(sheet).single { it.contains(StatementCsv.OPENING_LABEL) }.contains("<v>50</v>"), "the opening line is the amount itself")
        assertTrue(rowsOf(sheet).last { it.contains(Unsigned.CUSTOMER_OWED_SUMMARY) }.contains("<v>60</v>"), "the closing line is the amount itself")
        // The label is text; the date beside it is a real Excel date, so the cell holds a serial, not the ISO string.
        assertTrue(sheet.contains(">تاريخ الإنشاء<") && !sheet.contains(">2026-11-29<"))
        assertTrue(Regex("""<c r="B3" s="13"><v>\d+</v>""").containsMatchIn(sheet))
        assertTrue(sheet.none { it in '\u2066'..'\u2069' || it in '\u202A'..'\u202E' || it == '\u200E' || it == '\u200F' }, "Excel shows bidi controls as boxes")
    }

    @Test fun emptyStatementNeverWritesAReversedRange() {
        val sheet = unzip(XlsxStatement.build(null, "علي", "العميل", "ريال", "YER", "2026-11-29", "باقي", emptyList(), 0, debtLabel = "د", paymentLabel = "ع")).getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("<f>SUM(E7:E7)</f>") && sheet.contains("<f>SUM(D7:D7)</f>"), sheet)
    }

    @Test fun noBidiControlsInAnySheetStringEvenWithPhoneAndPeriod() {
        val parts = unzip(XlsxStatement.build("محل", "علي", "العميل", "ريال", "YER", "2026-11-29", "باقي", emptyList(), 0, partyPhone = "0501234567", periodLine = "من 1/1/2026 إلى 31/1/2026"))
        for ((name, x) in parts) assertTrue(x.none { it in '\u2066'..'\u2069' }, name)
    }

    /** A phone number with spaces or a leading + must keep its order in the RTL sheet without bidi control characters: its cell reads left-to-right. */
    @Test fun phoneAndDateCellsReadLeftToRight() {
        val parts = unzip(XlsxStatement.build("محل", "علي", "العميل", "ريال", "YER", "2026-11-29", "باقي الدين عنده", emptyList(), 0, partyPhone = "+967 77 123 4567"))
        val sheet = parts.getValue("xl/worksheets/sheet1.xml")
        assertTrue(Regex("""<c r="E4" s="10" t="inlineStr"><is><t xml:space="preserve">\+967 77 123 4567</t>""").containsMatchIn(sheet))
        // The creation date is a real Excel date (a serial number with the d/m/yyyy display format), not text.
        assertTrue(Regex("""<c r="B3" s="13"><v>\d+</v>""").containsMatchIn(sheet), "creation date is a real date value")
        val styles = parts.getValue("xl/styles.xml")
        // The count is the file's own count, not a literal every new style has to be told about; what this case is about
        // is that a cell reads left to right.
        val xfCount = Regex("<xf [^>]*>").findAll(styles.substringAfter("<cellXfs").substringBefore("</cellXfs>")).count()
        assertTrue(styles.contains("<cellXfs count=\"$xfCount\">") && styles.contains("readingOrder=\"1\""), "the style count is the file's own and a cell reads left to right")
        assertTrue(styles.contains("""formatCode="d/m/yyyy""""), "dates display as d/m/yyyy")
    }

    @Test fun theSheetFilterAndTheWorkbookFilterNameCoverTheSameRange() {
        // Two places name the filter's extent: the sheet's autoFilter and the workbook's _FilterDatabase name. Excel reads
        // the name when it opens the filter, so a column added to one and not the other is a filter that hides or keeps
        // the wrong column depending on the program. This asserts they are the same range, not a literal.
        val parts = unzip(XlsxStatement.build("محل", "علي", "العميل", "ريال", "YER", "2026-11-29", "باقي الدين عنده", emptyList(), 0))
        val sheet = parts.getValue("xl/worksheets/sheet1.xml")
        val sheetRef = Regex("""<autoFilter ref="([A-Z]+)(\d+):([A-Z]+)(\d+)"/>""").find(sheet)
            ?: error("the sheet has no autoFilter")
        val nameRef = Regex("""\$([A-Z]+)\$(\d+):\$([A-Z]+)\$(\d+)""").find(parts.getValue("xl/workbook.xml"))
            ?: error("the workbook has no filter range name")
        assertEquals(sheetRef.groupValues.subList(1, 5), nameRef.groupValues.subList(1, 5),
            "the sheet filter and the workbook's filter name must name the same range")
        assertEquals(listOf("A", "7", "I", "7"), sheetRef.groupValues.subList(1, 5),
            "the filter covers all nine columns, the note column included")
    }
}
