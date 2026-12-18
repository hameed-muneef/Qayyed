package app.qayyid.data

import app.qayyid.S
import app.qayyid.domain.Budgets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * Verifies the native budget statement exporter's split Remaining / Overrun columns,
 * non-netted vertical totals, CSV/XLSX/Text output, and optional expense details.
 */
class BudgetStatementExportTest {
    private val december = Budgets.Period("2026-12-01", "2026-12-31")
    private val budget = Budgets.Budget(
        id = "b1",
        name = "ميزانية البيت",
        currency = "SAR",
        period = december,
        lines = listOf(
            Budgets.Line("طعام", 100_000L, "أمينة"),
            Budgets.Line("فواتير", 30_000L, "أحمد"),
        ),
    )

    private fun expense(id: String, cat: String, minor: Long, date: String, note: String? = null, cancelled: Boolean = false, cur: String = "SAR") =
        CashItem(id, CashKind.EXPENSE, CashSource.MANUAL, cat, cur, minor, date, note = note, cancelled = cancelled)

    private val items = listOf(
        expense("e1", "طعام", 40_000L, "2026-12-05", "مقاضي الأسبوع"),
        expense("e2", "فواتير", 45_000L, "2026-12-08", "فاتورة الكهرباء"),
        expense("e3", "فواتير", 50_000L, "2026-12-09", "ملغاة", cancelled = true),
        expense("e4", "طعام", 10_000L, "2026-12-10", "عملة أخرى", cur = "USD"),
    )

    private val progress = Budgets.progress(budget, "2026-12-15") { cat ->
        spentInCategory(items, budget.currency, budget.period, cat)
    }

    @Test fun modelSplitsRemainingAndOverrunWithNonNettedTotals() {
        val m = BudgetStatementExport.build(progress, items, "2026-12-15", "بيت حامد")
        assertEquals(2, m.rows.size)

        val food = m.rows[0]
        assertEquals(60_000L, food.remainingMinor)
        assertEquals(0L, food.overMinor)
        assertFalse(food.over)

        val bills = m.rows[1]
        assertEquals(0L, bills.remainingMinor)
        assertEquals(15_000L, bills.overMinor)
        assertTrue(bills.over)

        // Vertical column totals are summed independently (never netted: 600.00 remaining, 150.00 overrun).
        assertEquals(60_000L, m.totalRemainingLinesMinor)
        assertEquals(15_000L, m.totalOverLinesMinor)
        assertEquals(45_000L, m.netRemainingMinor)
        assertEquals(2, m.details.size)
    }

    @Test fun csvCarriesBothColumnsAndTotals() {
        val file = BudgetStatementExport.csv(progress, items, "2026-12-15", "بيت حامد", includeDetails = true)
        assertTrue(file.fileName.endsWith(".csv"))
        val text = String(file.bytes, Charsets.UTF_8)
        assertTrue(text.contains(S.budgetColRemaining))
        assertTrue(text.contains(S.budgetColOver))
        assertTrue(text.contains("600,0,40%"))
        assertTrue(text.contains("0,150,150%"))
        assertTrue(text.contains("${S.budgetSummaryTotal},,1300,850,600,150,65%"))
        assertTrue(text.contains("مقاضي الأسبوع"))
        assertFalse(text.contains("ملغاة"))
    }

    @Test fun xlsxProducesValidArchiveWithSplitColumns() {
        val file = BudgetStatementExport.xlsx(progress, items, "2026-12-15", "بيت حامد", includeDetails = false)
        assertTrue(file.fileName.endsWith(".xlsx"))
        var sheetXml = ""
        ZipInputStream(ByteArrayInputStream(file.bytes)).use { z ->
            while (true) {
                val entry = z.nextEntry ?: break
                if (entry.name == "xl/worksheets/sheet1.xml") {
                    sheetXml = z.readBytes().toString(Charsets.UTF_8)
                }
            }
        }
        assertTrue(sheetXml.contains(S.budgetColRemaining))
        assertTrue(sheetXml.contains(S.budgetColOver))
        assertTrue(sheetXml.contains("<v>600</v>"))
        assertTrue(sheetXml.contains("<v>150</v>"))
        assertFalse(sheetXml.contains("مقاضي الأسبوع"))
    }

    @Test fun plainTextRespectsIncludeDetailsToggle() {
        val without = BudgetStatementExport.plainText(progress, items, "2026-12-15", "بيت حامد", includeDetails = false)
        val withDetails = BudgetStatementExport.plainText(progress, items, "2026-12-15", "بيت حامد", includeDetails = true)
        assertFalse(without.contains(S.budgetDetailsTitle))
        assertTrue(withDetails.contains(S.budgetDetailsTitle))
        assertTrue(withDetails.contains("فاتورة الكهرباء"))
    }
}
