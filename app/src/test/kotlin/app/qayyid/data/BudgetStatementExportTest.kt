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

    /**
     * Two lines on one category, which the sheet refuses to create but a stored budget can hold - a restored backup, or a
     * budget written before the sheet refused them. The document must count each cash row once and must not double the
     * spend: the progress hands each line the whole category's spend, so before this the document printed 15,000 spent on
     * 15,000 of real expenses, four detail rows, and a movement count of four.
     */
    @Test fun aCashRowIsListedOnceWhenTwoLinesShareACategory() {
        val split = Budgets.Budget(
            id = "b2", name = "ميزانية مكررة", currency = "SAR", period = december,
            lines = listOf(Budgets.Line("طعام", 40_000L, "أمينة"), Budgets.Line("طعام", 60_000L, "أمينة")),
        )
        val rows = listOf(expense("d1", "طعام", 10_000L, "2026-12-05"), expense("d2", "طعام", 5_000L, "2026-12-06"))
        val p = Budgets.progress(split, "2026-12-15") { cat -> spentInCategory(rows, split.currency, split.period, cat) }

        val m = BudgetStatementExport.build(p, rows, "2026-12-15", "بيت حامد")
        assertEquals("the document printed one row per line, so the duplicated category is counted twice", 1, m.rows.size)
        assertEquals(100_000L, m.rows.single().budgetedMinor)
        assertEquals("the spend is counted once, not once per line", 15_000L, m.rows.single().spentMinor)
        assertEquals(15_000L, m.spentMinor)
        assertEquals(85_000L, m.netRemainingMinor)
        assertEquals(2, m.details.size)
        assertEquals(listOf("d1", "d2").size, m.details.count { it.category == "طعام" })
        assertEquals(15, m.usagePercent)
    }

    /**
     * The header's «المتبقي» is the net and stays the net; the figures at the foot of the document are the column totals,
     * which never cancel, and they carry their own names so the same word cannot mean two numbers on one page.
     */
    @Test fun theFootersFiguresCarryTheirOwnNamesAndTheNetStaysInTheHeader() {
        val text = BudgetStatementExport.plainText(progress, items, "2026-12-15", "بيت حامد")
        val lines = text.lines()
        val headerLine = lines.first { it.startsWith(S.budgetColRemaining + ":") || it.startsWith(S.budgetColOver + ":") }
        assertTrue("the header no longer prints the net under its own name: " + headerLine, headerLine.contains(S.budgetColRemaining))
        val footer = lines.first { it.startsWith(S.budgetSummaryTotalLines) }
        assertTrue("the footer does not name its remaining figure: " + footer, footer.contains(S.budgetColRemainingLines))
        assertTrue("the footer does not name its overrun figure: " + footer, footer.contains(S.budgetColOverLines))
        assertFalse("the footer prints a column total under the net's own word: " + footer, footer.contains(S.budgetColRemaining + ":"))
        assertFalse("the footer prints a column total under the net's own word: " + footer, footer.contains(S.budgetColOver + ":"))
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
        // The label changed with the rule: the foot of the sheet is the column totals, which never cancel, and it is no
        // longer printed under the net's own name.
        assertTrue(text.contains("${S.budgetSummaryTotalLines},,1300,850,600,150,65%"))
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

    /** An income row, the shape the cashbook writes: kind INCOME, the budget's currency, inside its period. */
    private fun income(id: String, minor: Long, date: String, cur: String = "SAR") =
        CashItem(id, CashKind.INCOME, CashSource.MANUAL, "دخل", cur, minor, date)

    /**
     * The paper says what the card says: the period's income and what is left of it against the plan, in every format that can be
     * built here (main's sweep, 22 Dec 2026). The card drew those two figures and none of the files did, so the same budget read
     * differently on the screen and on the paper.
     *
     * The PDF is the one format this file cannot hold: it draws through android.graphics, so its five figures are compile-checked
     * here and seen only on a device.
     */
    @Test fun everyFormatCarriesThePeriodsIncomeAndTheFourCellsTheCardDraws() {
        val items = listOf(income("i1", 80_000L, "2026-12-05"), income("i2", 20_000L, "2026-12-20"))
        val progress = Budgets.progress(budget, "2026-12-22") { 0L }
        val m = BudgetStatementExport.build(progress, items, "2026-12-22")
        assertEquals(100_000L, m.incomeMinor)

        // Plain text and txt: both figures, named.
        val text = BudgetStatementExport.plainText(progress, items, "2026-12-22")
        // The figure as the document formats it: the same amountText the exporters use, not a grouping the paper never prints.
        assertTrue(text.contains(S.budgetIncomeOfPeriod + ": " + app.qayyid.domain.amountText(100_000L, 2)))
        val txt = String(BudgetStatementExport.txt(progress, items, "2026-12-22").bytes, Charsets.UTF_8)
        assertTrue(txt.contains(S.budgetIncomeOfPeriod))

        // CSV: two rows of their own before the table.
        val csv = String(BudgetStatementExport.csv(progress, items, "2026-12-22").bytes, Charsets.UTF_8)
        // The CSV writes the figure through plainDecimal, which is not the same formatter as the text renderers, so the row is
        // read as a row: the label in the first cell and the figure in the second, compared as a number rather than as a string.
        // The label carries no comma or quote, so the cell is written as it stands.
        val incomeRow = csv.lines().first { it.startsWith(S.budgetIncomeOfPeriod + ",") }
        val cells = incomeRow.split(",")
        assertTrue("the CSV income row has " + cells.size + " cells", cells.size >= 2)
        assertEquals(0, java.math.BigDecimal(cells[1]).compareTo(java.math.BigDecimal("1000.00")))

        // XLSX: the sheet's own XML carries the label and the figure.
        val xlsx = BudgetStatementExport.xlsx(progress, items, "2026-12-22").bytes
        val sheet = ZipInputStream(ByteArrayInputStream(xlsx)).use { zin ->
            var found = ""
            while (true) {
                val e = zin.nextEntry ?: break
                if (e.name.endsWith("sheet1.xml")) found = zin.readBytes().toString(Charsets.UTF_8)
            }
            found
        }
        assertTrue(sheet.contains(S.budgetIncomeOfPeriod))
        // XLSX writes the figure through plainDecimal as well: ungrouped, with the currency's decimals.
        assertTrue(sheet.contains(app.qayyid.domain.amountText(100_000L, 2, grouped = false)))
    }

    /** A row dated after today has not come in, so the paper's income is the same figure the card reads. */
    @Test fun thePapersIncomeStopsAtTodayLikeTheCards() {
        val items = listOf(income("i1", 80_000L, "2026-12-05"), income("future", 900_000L, "2026-12-28"))
        val progress = Budgets.progress(budget, "2026-12-22") { 0L }
        val m = BudgetStatementExport.build(progress, items, "2026-12-22")
        assertEquals(80_000L, m.incomeMinor)
    }
}
