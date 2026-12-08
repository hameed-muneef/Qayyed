package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Table one states the real currencies as they are: one line per currency, and no line that adds two currencies together.
 *
 * A total across currencies is only meaningful through a rate, and the rate is the estimate in table two. A grand total in
 * table one would look like money owed when it is three different monies added up, so this test pins the absence of that
 * line: 600.00 YER + 80.00 USD + 50.00 SAR is 730.00 of nothing, and no format may print it. The test is written so that a
 * later edit that quietly adds the line fails here rather than on a customer's phone.
 */
class ConvertedStatementNoGrandTotalTest {
    private val notMoney = ConvertedStatementFixture.THE_SUM_THAT_IS_NOT_MONEY // 73,000 minor units

    @Test fun theCsvRealTableHasOneLinePerCurrencyAndNoLineAcrossThem() {
        val rows = ConvertedStatementFixture.csvRealRows()
        assertEquals("one line per currency", 3, rows.size)
        assertEquals(listOf("ريال يمني", "دولار أمريكي", "ريال سعودي"), rows.map { it[0] })
        assertEquals(
            listOf(ConvertedStatementFixture.YER_OWED, ConvertedStatementFixture.USD_OWED, ConvertedStatementFixture.SAR_OWED),
            rows.map { ConvertedStatementFixture.minor(it[2]) },
        )
        assertFalse("no line adds the three together", rows.any { ConvertedStatementFixture.minor(it[2]) == notMoney })
    }

    @Test fun theSheetRealTableHasOneLinePerCurrencyAndNoLineAcrossThem() {
        val rows = ConvertedStatementFixture.xlsxRealRows()
        assertEquals("one line per currency", 3, rows.size)
        assertEquals(
            listOf(ConvertedStatementFixture.YER_OWED, ConvertedStatementFixture.USD_OWED, ConvertedStatementFixture.SAR_OWED),
            rows.map { ConvertedStatementFixture.minor(ConvertedStatementFixture.xlsxValue(it, "C").orEmpty()) },
        )
        assertFalse("no line adds the three together",
            rows.any { ConvertedStatementFixture.minor(ConvertedStatementFixture.xlsxValue(it, "C").orEmpty()) == notMoney })
    }

    @Test fun thePageRealTableHasOneLinePerCurrencyAndNoLineAcrossThem() {
        val rows = ConvertedStatementFixture.pdf().realRows
        assertEquals("one line per currency", 3, rows.size)
        assertEquals(
            listOf(ConvertedStatementFixture.YER_OWED, ConvertedStatementFixture.USD_OWED, ConvertedStatementFixture.SAR_OWED),
            rows.map { ConvertedStatementFixture.minor(it.cells[2]) },
        )
        assertFalse("no line adds the three together", rows.any { ConvertedStatementFixture.minor(it.cells[2]) == notMoney })
    }
}
