package app.qayyid.data

import app.qayyid.S
import app.qayyid.domain.Side
import app.qayyid.export.StatementCsv
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The page, the sheet and the CSV are the same statement, so they state the same figures for the same input.
 *
 * The three formats are written by three writers, and the one thing they must never do is disagree: a merchant who sends
 * the PDF and keeps the Excel file is holding two documents that claim to describe the same day. This reads each of them
 * as its reader's tool reads it and compares the two figures that matter, the per-currency totals in the real table and
 * the converted total at the bottom.
 */
class ConvertedStatementCrossFormatTest {
    // The fixture leaves one currency without a rate, so the closing line of the estimate is the partial line and states no
    // direction; the three formats must still agree on it and on the figure under it.
    private val closing = ConvertedStatementFixture.PARTIAL_CLOSING

    @Test fun allThreeStateTheSameTotalForEachCurrency() {
        val csv = ConvertedStatementFixture.csvRealRows().associate { it[0] to ConvertedStatementFixture.minor(it[2]) }
        val sheet = ConvertedStatementFixture.xlsxRealRows().associate { row ->
            ConvertedStatementFixture.xlsxValue(row, "A").orEmpty() to
                ConvertedStatementFixture.minor(ConvertedStatementFixture.xlsxValue(row, "C").orEmpty())
        }
        val page = ConvertedStatementFixture.pdf().realRows.associate { it.cells[0] to ConvertedStatementFixture.minor(it.cells[2]) }
        val expected = mapOf(
            S.currencyName("YER") to ConvertedStatementFixture.YER_OWED,
            S.currencyName("USD") to ConvertedStatementFixture.USD_OWED,
            S.currencyName("SAR") to ConvertedStatementFixture.SAR_OWED,
        )
        assertEquals(expected, csv)
        assertEquals("the sheet states the same per-currency totals as the CSV", csv, sheet)
        assertEquals("the page states the same per-currency totals as the CSV", csv, page)
    }

    @Test fun allThreeStateTheSameConvertedTotal() {
        val csv = ConvertedStatementFixture.minor(
            ConvertedStatementFixture.csvConvertedRows().last { it[2] == closing }[5])
        val sheet = ConvertedStatementFixture.minor(
            ConvertedStatementFixture.xlsxValue(ConvertedStatementFixture.xlsxRowWith(closing), "F").orEmpty())
        val page = ConvertedStatementFixture.minor(
            ConvertedStatementFixture.pdf().convertedRows.last { it.total && it.cells[2] == closing }.cells[5])
        assertEquals(ConvertedStatementFixture.CONVERTED_TOTAL, csv)
        assertEquals("the sheet states the same converted total as the CSV", csv, sheet)
        assertEquals("the page states the same converted total as the CSV", csv, page)
    }
}
