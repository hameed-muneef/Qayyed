package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * This fixture's customer holds no money with the shop, so table one for him is one closing line per currency, and no
 * line adds two currencies together.
 *
 * The fixture overpays nowhere: every amount is a debt or a payment that leaves something owed. For a customer who does
 * hold money the block has a second line, and that case lives in [ConvertedStatementWalletLineTest] - table one is always
 * the closing block the statement prints, one line or two, and never a flattened one-line-per-currency reduction.
 *
 * A total across currencies is only meaningful through a rate, and the rate is the estimate in table two. A grand total in
 * table one would look like money owed when it is three different monies added up, so this test pins the absence of that
 * line: 600.00 YER + 80.00 USD + 50.00 SAR is 730.00 of nothing, and no format may print it.
 */
class ConvertedStatementNoGrandTotalTest {
    private val notMoney = ConvertedStatementFixture.THE_SUM_THAT_IS_NOT_MONEY // 73,000 minor units

    @Test fun thisFixtureHasNoWalletSoTheCsvRealTableIsOneLinePerCurrencyWithNoLineAcrossThem() {
        val rows = ConvertedStatementFixture.csvRealRows()
        assertEquals("this fixture holds no wallet, so one closing line per currency", 3, rows.size)
        assertEquals(listOf("ريال يمني", "دولار أمريكي", "ريال سعودي"), rows.map { it[0] })
        assertEquals(
            listOf(ConvertedStatementFixture.YER_OWED, ConvertedStatementFixture.USD_OWED, ConvertedStatementFixture.SAR_OWED),
            rows.map { ConvertedStatementFixture.minor(it[2]) },
        )
        assertFalse("no line adds the three together", rows.any { ConvertedStatementFixture.minor(it[2]) == notMoney })
    }

    @Test fun thisFixtureHasNoWalletSoTheSheetRealTableIsOneLinePerCurrencyWithNoLineAcrossThem() {
        val rows = ConvertedStatementFixture.xlsxRealRows()
        assertEquals("this fixture holds no wallet, so one closing line per currency", 3, rows.size)
        assertEquals(
            listOf(ConvertedStatementFixture.YER_OWED, ConvertedStatementFixture.USD_OWED, ConvertedStatementFixture.SAR_OWED),
            rows.map { ConvertedStatementFixture.minor(ConvertedStatementFixture.xlsxValue(it, "C").orEmpty()) },
        )
        assertFalse("no line adds the three together",
            rows.any { ConvertedStatementFixture.minor(ConvertedStatementFixture.xlsxValue(it, "C").orEmpty()) == notMoney })
    }

    @Test fun thisFixtureHasNoWalletSoThePageRealTableIsOneLinePerCurrencyWithNoLineAcrossThem() {
        val rows = ConvertedStatementFixture.pdf().realRows
        assertEquals("this fixture holds no wallet, so one closing line per currency", 3, rows.size)
        assertEquals(
            listOf(ConvertedStatementFixture.YER_OWED, ConvertedStatementFixture.USD_OWED, ConvertedStatementFixture.SAR_OWED),
            rows.map { ConvertedStatementFixture.minor(it.cells[2]) },
        )
        assertFalse("no line adds the three together", rows.any { ConvertedStatementFixture.minor(it.cells[2]) == notMoney })
    }
}
