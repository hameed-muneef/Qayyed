package app.qayyid.data

import app.qayyid.S
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A currency the person typed no rate for is named in the document, in every format.
 *
 * It is not converted, it is not counted as zero, and it is not quietly left out: it keeps its own line in the real table,
 * it is named where the estimate could not take it, and no converted row carries its figure. A statement that showed
 * "0" beside it would be stating that the debt had gone.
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
        assertEquals("the real table states the figure in its own currency", "50", real[2])
        val converted = ConvertedStatementFixture.csvConvertedRows()
        assertFalse("no converted row carries its figure", converted.any { row -> row.any { it == "50" } })
        assertFalse("and none stands a zero in its place", converted.any { row -> row.any { it == "0" } })
    }

    @Test fun theSheetNamesItOnceAndPrintsNoZeroInTheEstimate() {
        val named = ConvertedStatementFixture.xlsxRows().count { it.contains(">${S.oneCurrencyMissing} $sar<") }
        assertEquals("one line names it, once", 1, named)
        val data = ConvertedStatementFixture.xlsxDataRows()
        assertFalse("no converted row carries its figure", data.any { it.contains("<v>50</v>") })
        assertFalse("and none stands a zero in its place", data.any { it.contains("<v>0</v>") })
        val real = ConvertedStatementFixture.xlsxRealRows().single { it.contains(">$sar<") }
        assertEquals("50", ConvertedStatementFixture.xlsxValue(real, "C"))
    }

    /**
     * The closing line of an estimate that left a currency out states no direction.
     *
     * Its figure is the sum of what could be converted, so a word like «باقي الدين عنده» on it would claim a direction for
     * an account whose remainder is not in the sum at all. It says the total is not the whole account, in the app's own
     * words, and the direction word is absent. With a rate for every currency the line is the whole account and closes in
     * the book's own words again, which the second half of this test pins.
     */
    @Test fun thePartialEstimateClosesWithoutADirection() {
        val closingRow = ConvertedStatementFixture.csvConvertedRows().last()
        assertEquals("the closing line says the total is partial", S.noRateTail, closingRow[2])
        assertTrue("and carries no direction word", closingRow[6].isBlank())
        assertEquals("no direction word anywhere on it", "", closingRow[6])

        // Every currency converted: the line is the whole account and states the direction in the book's own words.
        val full = ConvertedStatementFixture.documentAllRates()
        assertEquals(1, full.bottom.size)
        assertEquals(app.qayyid.export.StatementCsv.wording(Side.RECEIVABLE).remaining, full.bottom[0].label)
        assertTrue("the direction word is back", full.bottom[0].label.contains("باقي"))
    }

    @Test fun thePageNamesItAndDrawsNoZeroForIt() {
        val content = ConvertedStatementFixture.pdf()
        assertEquals("one line names it, once", 1, content.unconverted.size)
        assertTrue(content.unconverted[0].contains(sar))
        val drawn = content.convertedRows.flatMap { it.cells.toList() }
        assertFalse("no converted row carries its figure", drawn.any { it == "50" })
        assertFalse("and none stands a zero in its place", drawn.any { it == "0" })
        assertTrue("the real table still states it",
            content.realRows.any { it.cells[0] == sar && it.cells[2] == "50" })
    }
}
