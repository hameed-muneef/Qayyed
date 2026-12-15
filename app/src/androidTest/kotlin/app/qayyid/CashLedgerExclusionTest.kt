package app.qayyid

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import app.qayyid.data.CashItem
import app.qayyid.data.CashKind
import app.qayyid.data.CashSource
import app.qayyid.ui.CashDateGroupedLedger
import app.qayyid.ui.ExclusionCause
import app.qayyid.ui.OneCurrencyView
import app.qayyid.ui.QayyidTheme
import app.qayyid.ui.cashRowsInBase
import app.qayyid.ui.dayNetText
import app.qayyid.ui.formatMoney
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class CashLedgerExclusionTest {
    @get:Rule val rule = createComposeRule()
    @After fun reset() = OneCurrencyView.clear()

    private fun verify(rate: Long?, foreignMinor: Long, cause: ExclusionCause, expectedNote: String) {
        val base = "YER"
        val included = CashItem("base", CashKind.INCOME, CashSource.MANUAL, S.cashIncomeWord, base, 10_000L, "2026-12-01")
        val excluded = included.copy(id = "foreign", currency = "USD", amountMinor = foreignMinor)
        rate?.let { OneCurrencyView.putRate("USD", it) }
        val converted = cashRowsInBase(listOf(included, excluded), base)
        assertEquals(listOf(included, excluded), converted.items)
        assertEquals(listOf(excluded to cause), converted.rejected)
        if (rate != null) assertFalse(expectedNote.contains(S.noRateShort))
        rule.setContent {
            QayyidTheme {
                CashDateGroupedLedger(items = converted.items, currency = base, base = base,
                    emptyText = S.cashEmptyPeriod, excludedRows = converted.rejected.toMap(),
                    onOpenLinkedEntry = {}, onInspect = {}, onDelete = {})
            }
        }
        rule.onNodeWithTag("cash_day_amount", useUnmergedTree = true).assertIsDisplayed().assertTextEquals(dayNetText(10_000L, base))
        rule.onNodeWithTag("cash_day_exclusions", useUnmergedTree = true).assertIsDisplayed().assertTextEquals(expectedNote)
        rule.onNodeWithTag("cash_row_amount_foreign", useUnmergedTree = true).assertIsDisplayed()
            .assertTextEquals(formatMoney(foreignMinor, "USD"))
        rule.onNodeWithTag("cash_row_exclusion_foreign", useUnmergedTree = true).assertIsDisplayed().assertTextEquals(expectedNote)
        captureFxExclusionEvidence("fx_cash_row_" + cause.name.lowercase())
    }

    @Test fun aRowThatCouldNotConvertWithARateKeepsItsAmountAndDoesNotSayNoRate() =
        verify(2_000_000L, Long.MAX_VALUE, ExclusionCause.CONVERSION_OVERFLOW, S.excludedTooLarge(S.currencyShort("USD")))

    @Test fun aRowWithoutARateKeepsItsAmountAndNamesTheMissingRate() =
        verify(null, 1_990L, ExclusionCause.NO_RATE, S.excludedNoRate(S.currencyShort("USD")))
}
