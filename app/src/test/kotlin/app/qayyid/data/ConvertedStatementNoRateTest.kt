package app.qayyid.data

import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A currency the person typed no rate for is named in the document, in every format.
 *
 * It is not converted, it is not counted as zero, and it is not quietly left out: it keeps its own line in the real table,
 * it is named where the estimate could not take it, and no converted row carries its figure. A statement that showed
 * "0.00" beside it would be stating that the debt had gone.
 */
class ConvertedStatementNoRateTest {
    private val sar = S.currencyName("SAR")

    @Test fun theCsvNamesTheCurrencyItCouldNotConvert() {
        val named = ConvertedStatementFixture.csvNoRateLines()
        assertEquals("one line names it, once", 1, named.size)
        assertTrue("the line names the currency: ${named[0]}", named[0].contains(sar))
    }

    @Test fun theCsvKeepsItsRealFigureAndPrintsNoZeroInTheEstimate() {
        val real = ConvertedStatementFixture.csvRealRows().single { it[0] == sar }
        assertEquals("the real table states the figure in its own currency", "50.00", real[2])
        val converted = ConvertedStatementFixture.csvConvertedRows()
        assertFalse("no converted row carries its figure", converted.any { row -> row.any { it == "50.00" } })
        assertFalse("and none stands a zero in its place", converted.any { row -> row.any { it == "0.00" } })
    }

    @Test fun theSheetNamesItOnceAndPrintsNoZeroInTheEstimate() {
        val named = ConvertedStatementFixture.xlsxRows().count { it.contains(">${S.oneCurrencyMissing} $sar<") }
        assertEquals("one line names it, once", 1, named)
        val data = ConvertedStatementFixture.xlsxDataRows()
        assertFalse("no converted row carries its figure", data.any { it.contains("<v>50.00</v>") })
        assertFalse("and none stands a zero in its place", data.any { it.contains("<v>0.00</v>") })
        val real = ConvertedStatementFixture.xlsxRealRows().single { it.contains(">$sar<") }
        assertEquals("50.00", ConvertedStatementFixture.xlsxValue(real, "C"))
    }

    @Test fun thePageNamesItAndDrawsNoZeroForIt() {
        val content = ConvertedStatementFixture.pdf()
        assertEquals("one line names it, once", 1, content.unconverted.size)
        assertTrue(content.unconverted[0].contains(sar))
        val drawn = content.convertedRows.flatMap { it.cells.toList() }
        assertFalse("no converted row carries its figure", drawn.any { it == "50.00" })
        assertFalse("and none stands a zero in its place", drawn.any { it == "0.00" })
        assertTrue("the real table still states it",
            content.realRows.any { it.cells[0] == sar && it.cells[2] == "50.00" })
    }
}
