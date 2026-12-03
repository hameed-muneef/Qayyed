package app.qayyid.export

import app.qayyid.domain.AccountKey
import app.qayyid.domain.Ledger
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The merchant's note reaches the single-currency CSV and both Excel files, in a column of its own at the end. */
class StatementNoteTest {
    private val acc = AccountKey("p1", Side.RECEIVABLE, "YER")
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun sheetOf(b: ByteArray): String {
        var out = ""
        ZipInputStream(ByteArrayInputStream(b)).use { z -> while (true) { val e = z.nextEntry ?: break; val t = String(z.readBytes(), Charsets.UTF_8); if (e.name == "xl/worksheets/sheet1.xml") out = t } }
        return out
    }
    private fun rowXml(sheet: String, ref: String) =
        Regex("<row [^>]*>.*?</row>", RegexOption.DOT_MATCHES_ALL).findAll(sheet).map { it.value }.single { it.contains(ref) }
    private fun cell(row: String, col: String): String =
        Regex("""<c r="$col\d+"[^>]*>(?:<f>[^<]*</f>)?(?:<v>([^<]*)</v>|<is><t[^>]*>([^<]*)</t></is>)""").find(row)
            ?.let { it.groupValues[1] + it.groupValues[2] } ?: error("no cell in column $col")

    @Test fun theCsvCarriesTheNoteInItsLastColumnAndTheLabelStaysInItsOwn() {
        val l = Ledger(setOf("YER"))
        l.recordDebt(acc, Minor(10_000), "2026-01-01").ok()
        l.recordPayment(acc, Minor(2_500), "2026-01-02").ok()
        val debtId = l.entries.first().id
        val lines = String(StatementCsv.exportAccount(l, acc, notes = mapOf(debtId to "بضاعة")), Charsets.UTF_8)
            .removePrefix("\uFEFF").trimEnd().split("\r\n").map { it.split(",") }
        assertEquals("ملاحظة", lines[0][8])
        assertEquals("دين عنده", lines[1][1], "the label is still the entry type")
        assertEquals("بضاعة", lines[1][8])
        assertEquals("", lines[2][8], "an entry with no note leaves the cell empty")
        for (row in lines) assertEquals(9, row.size)
    }

    @Test fun aNoteThatCouldBeAFormulaIsGuardedLikeEveryOtherTextCell() {
        val l = Ledger(setOf("YER"))
        l.recordDebt(acc, Minor(10_000), "2026-01-01").ok()
        val text = String(StatementCsv.exportAccount(l, acc, notes = mapOf(l.entries.first().id to "=1+1")), Charsets.UTF_8)
        assertTrue(text.contains(",'=1+1\r\n"))
    }

    private val rows = listOf(
        XlsxStatement.Row("2026-01-01", "D-1", "دين عنده", 10_000L, 10_000L, note = "بضاعة"),
        XlsxStatement.Row("2026-01-02", "P-2", "دفع لي", -2_500L, 7_500L),
        XlsxStatement.Row("2026-01-03", "D-3", "دين عنده", 1_000L, 8_500L, note = "ك".repeat(300)),
    )

    @Test fun theSheetHasTheNoteInColumnIAndTheEightFiguresStayWhereTheyWere() {
        val sheet = sheetOf(XlsxStatement.build(null, "علي", "العميل", "ريال يمني", "2026-11-29", Unsigned.BALANCE_COLUMN, rows, 8_500L, debtLabel = "دين عنده", paymentLabel = "دفع لي"))
        val first = rowXml(sheet, "D-1")
        assertEquals("بضاعة", cell(first, "I"))
        assertEquals("100.00", cell(first, "E"), "the debt is still in E")
        assertEquals("100.00", cell(first, "F"), "the running balance is still in F")
        assertEquals("", cell(rowXml(sheet, "P-2"), "I"))
        assertEquals("ك".repeat(300), cell(rowXml(sheet, "D-3"), "I"), "a long note is written whole, not cut")
        assertTrue(Regex("""<c r="I\d+" s="1[45]" t="inlineStr">""").containsMatchIn(first), "the note cell wraps its text")
        assertTrue(sheet.contains(">" + XlsxStatement.NOTE_COLUMN + "<"))
        assertTrue(Regex("""<autoFilter ref="A\d+:I\d+"/>""").containsMatchIn(sheet), "the filter covers the new column")
        assertTrue(sheet.contains("""<col min="9" max="9" """))
        // Cells of a row must come in column order for Excel to open the file.
        val refs = Regex("""<c r="([A-Z])\d+"""").findAll(first).map { it.groupValues[1] }.toList()
        assertEquals(refs.sorted(), refs)
    }

    @Test fun theCombinedSheetCarriesTheNoteToo() {
        val sheet = sheetOf(XlsxStatement.buildCombined(null, "علي", "العميل", "2026-11-29", Unsigned.BALANCE_COLUMN,
            listOf(XlsxStatement.CurrencySection("YER", "ريال يمني", 0L, rows, 8_500L)), debtLabel = "دين عنده", paymentLabel = "دفع لي"))
        assertEquals("بضاعة", cell(rowXml(sheet, "D-1"), "I"))
        assertEquals("100.00", cell(rowXml(sheet, "D-1"), "E"))
        assertTrue(sheet.contains(">" + XlsxStatement.NOTE_COLUMN + "<"))
    }
}
