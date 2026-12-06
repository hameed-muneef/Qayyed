package app.qayyid.data

import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/** A month whose expenses are larger than its income: the net must reach every file as a figure with no sign, in its own cell. */
class CashbookExportNetTest {
    private val ledger = Snapshot(null, listOf("YER"), emptyList(), emptyList())
    private val deficitMonth = CashbookSnapshot(listOf(
        CashEntry("c1", CashKind.INCOME, "x", "YER", 30_000L, "2026-11-10"),
        CashEntry("c2", CashKind.EXPENSE, "x", "YER", 80_000L, "2026-11-11"),
    ), mode = Mode.BUSINESS)

    private fun csvLines(): List<List<String>> =
        String(CashbookExport.csv(ledger, deficitMonth, "YER", "", null, null, "2026-11-30").bytes, Charsets.UTF_8)
            .removePrefix("\uFEFF").split("\r\n").map { it.split(",") }

    @Test fun csvNetOfADeficitIsAnUnsignedFigureInItsOwnColumn() {
        val rows = csvLines()
        val header = rows.first()
        val netCol = header.indexOf(S.cashNetTitle)
        val stateCol = header.indexOf(S.cashNetState)
        val incomeCol = header.indexOf(S.cashIncomeWord)
        val expenseCol = header.indexOf(S.cashExpenseWord)
        assertTrue("the net has its own column", netCol > expenseCol && stateCol == netCol + 1)
        val net = rows.single { it.size > 3 && it[2] == "ملخص" && it[3] == S.cashNetTitle }
        assertEquals("", net[incomeCol])
        assertEquals("", net[expenseCol])
        assertEquals("500", net[netCol])
        assertEquals(S.cashDeficit, net[stateCol])
        // No cell of the file starts with a sign.
        assertFalse(rows.flatten().any { it.startsWith("-") || it.startsWith("+") })
        // The income and expense totals are the only figures in those two columns of the summary.
        val totalExpense = rows.single { it.size > 3 && it[2] == "ملخص" && it[3] == S.cashTotalExpense }
        assertEquals("800", totalExpense[expenseCol])
        assertEquals("", totalExpense[netCol])
    }

    @Test fun xlsxNetOfADeficitIsAnUnsignedFigureInItsOwnCell() {
        val bytes = CashbookExport.xlsx(ledger, deficitMonth, "YER", "", null, null, "2026-11-30").bytes
        var sheet = ""
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name == "xl/worksheets/sheet1.xml") sheet = String(z.readBytes(), Charsets.UTF_8)
            }
        }
        val rows = Regex("<row [^>]*>.*?</row>", RegexOption.DOT_MATCHES_ALL).findAll(sheet).map { it.value }.toList()
        val net = rows.single { it.contains(">" + S.cashNetTitle + "<") && it.contains(">ملخص<") }
        fun cell(col: String) = Regex("""<c r="$col\d+"[^>]*>(?:<v>([^<]*)</v>|<is><t>([^<]*)</t></is>)""").find(net)!!.let { it.groupValues[1] + it.groupValues[2] }
        assertEquals("", cell("G"))
        assertEquals("", cell("H"))
        assertEquals("500", cell("I"))
        assertEquals(S.cashDeficit, cell("J"))
        assertFalse(sheet.contains("<v>-"))
    }
}
