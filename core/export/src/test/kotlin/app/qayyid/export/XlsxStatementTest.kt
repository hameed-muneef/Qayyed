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
        assertEquals(setOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/styles.xml", "xl/worksheets/sheet1.xml"), parts.keys)
        val db = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        for ((n, x) in parts) db.parse(ByteArrayInputStream(x.toByteArray(Charsets.UTF_8))) // throws if not well formed
        val sheet = parts.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("rightToLeft=\"1\""))
        assertTrue(sheet.contains("<v>1234567.89</v>"), "amount must be a plain number cell")
        assertTrue(sheet.contains("<v>-25.00</v>"))
        assertTrue(sheet.contains("بقالة &lt;الأمل&gt; &amp; &quot;شركاه&quot;"))
        assertTrue(sheet.contains("state=\"frozen\"") && sheet.contains("ySplit=\"7\""), "header row must be frozen")
        assertTrue(sheet.contains("fitToPage") && sheet.contains("الرصيد السابق"))
        assertTrue(sheet.contains("كشف حساب") && sheet.contains("تاريخ الإنشاء") && sheet.contains("المرجع"))
    }

    @Test fun textIsNeverAFormula() {
        val bytes = XlsxStatement.build(null, "=HYPERLINK(\"x\")", "العميل", "ريال يمني", "2026-11-29", "الدين باقي عنده", emptyList(), 0)
        val sheet = unzip(bytes).getValue("xl/worksheets/sheet1.xml")
        assertTrue(!sheet.contains("<f>"))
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
        assertTrue(sheet.contains("ySplit=\"7\""), "the extra period row moves the frozen header down by one (no shop row here)")
    }
}
