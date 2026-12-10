package app.qayyid.data

import app.qayyid.domain.Side
import app.qayyid.export.StatementCsv
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The converted table adds up: the running balance and the total are computed from the converted rows that are printed,
 * so a reader who adds the column up with a pencil reaches the figure the document states.
 *
 * Every assertion here reads the document's own output, not the numbers the converter worked with: the CSV bytes, the
 * cells of the sheet, and the strings the page hands its table. Converting a total instead of the rows would put a figure
 * on the page that the rows above it do not reach, and that is what these tests would catch.
 */
class ConvertedStatementAddsUpTest {
    private val wording = StatementCsv.wording(Side.RECEIVABLE)
    private val debtTotal = "إجمالي " + wording.debt
    private val paymentTotal = "إجمالي " + wording.payment
    // This fixture has a currency with no rate typed, so the converted total is partial and its closing line states no
    // direction (it names the reason instead). The figure under it is still the sum of the printed rows, which is what this
    // test is about; the direction line is asserted in ConvertedStatementNoRateTest with a rate for every currency.
    private val closing = ConvertedStatementFixture.PARTIAL_CLOSING

    private fun figure(t: String?): Long = if (t.isNullOrBlank()) 0L else ConvertedStatementFixture.minor(t)

    @Test fun theCsvRowsAddUpToTheTotalItPrints() {
        val rows = ConvertedStatementFixture.csvConvertedRows()
        val data = rows.filter { it[0].isNotEmpty() } // a date means a converted row, not a total
        assertEquals("four converted rows", 4, data.size)
        val debts = data.sumOf { figure(it[4]) }
        val payments = data.sumOf { figure(it[3]) }
        assertEquals(ConvertedStatementFixture.CONVERTED_DEBTS, debts)
        assertEquals(ConvertedStatementFixture.CONVERTED_PAYMENTS, payments)
        assertEquals("the debts total is the debts column", debts, figure(rows.single { it[2] == debtTotal }[4]))
        assertEquals("the payments total is the payments column", payments, figure(rows.single { it[2] == paymentTotal }[3]))
        assertEquals("the printed column adds up to the last running balance", debts - payments, figure(data.last()[5]))
        assertEquals("and to the line that closes the estimate", debts - payments, figure(rows.last { it[2] == closing }[5]))
    }

    @Test fun theSheetRowsAddUpToTheTotalItPrints() {
        val data = ConvertedStatementFixture.xlsxDataRows()
        assertEquals("four converted rows", 4, data.size)
        val debts = data.sumOf { figure(ConvertedStatementFixture.xlsxValue(it, "E")) }
        val payments = data.sumOf { figure(ConvertedStatementFixture.xlsxValue(it, "D")) }
        assertEquals(ConvertedStatementFixture.CONVERTED_DEBTS, debts)
        assertEquals(ConvertedStatementFixture.CONVERTED_PAYMENTS, payments)
        assertEquals("the debts total is the debts column", debts,
            figure(ConvertedStatementFixture.xlsxValue(ConvertedStatementFixture.xlsxRowWith(debtTotal), "E")))
        assertEquals("the payments total is the payments column", payments,
            figure(ConvertedStatementFixture.xlsxValue(ConvertedStatementFixture.xlsxRowWith(paymentTotal), "D")))
        assertEquals("the printed column adds up to the last running balance", debts - payments,
            figure(ConvertedStatementFixture.xlsxValue(data.last(), "F")))
        assertEquals("and to the line that closes the estimate", debts - payments,
            figure(ConvertedStatementFixture.xlsxValue(ConvertedStatementFixture.xlsxRowWith(closing), "F")))
    }

    @Test fun thePageRowsAddUpToTheTotalItDraws() {
        val content = ConvertedStatementFixture.pdf()
        val data = content.convertedRows.filter { !it.total }
        assertEquals("four converted rows", 4, data.size)
        val debts = data.sumOf { figure(it.cells[4]) }
        val payments = data.sumOf { figure(it.cells[3]) }
        assertEquals(ConvertedStatementFixture.CONVERTED_DEBTS, debts)
        assertEquals(ConvertedStatementFixture.CONVERTED_PAYMENTS, payments)
        assertEquals("the debts total is the debts column", debts,
            figure(content.convertedRows.single { it.total && it.cells[2] == debtTotal }.cells[4]))
        assertEquals("the payments total is the payments column", payments,
            figure(content.convertedRows.single { it.total && it.cells[2] == paymentTotal }.cells[3]))
        assertEquals("the printed column adds up to the last running balance", debts - payments, figure(data.last().cells[5]))
        assertEquals("and to the line that closes the estimate", debts - payments,
            figure(content.convertedRows.last { it.total && it.cells[2] == closing }.cells[5]))
    }
}
