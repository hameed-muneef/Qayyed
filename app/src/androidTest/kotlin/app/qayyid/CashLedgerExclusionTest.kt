package app.qayyid

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.captureToImage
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

    private fun verify(rate: Long?, foreignMinor: Long, cause: ExclusionCause, expectedNote: String, scale: Float = 1f) {
        val base = "YER"
        val included = CashItem("base", CashKind.INCOME, CashSource.MANUAL, S.cashIncomeWord, base, 10_000L, "2026-12-01")
        val excluded = included.copy(id = "foreign", currency = "USD", amountMinor = foreignMinor, category = "بضاعة مستوردة")
        rate?.let { OneCurrencyView.putRate("USD", it) }
        val converted = cashRowsInBase(listOf(included, excluded), base)
        assertEquals(listOf(included, excluded), converted.items)
        assertEquals(listOf(excluded to cause), converted.rejected)
        if (rate != null) assertFalse(expectedNote.contains(S.noRateShort))
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
                QayyidTheme {
                    Box(Modifier.width(320.dp).testTag("fx_cash_rows_capture").verticalScroll(rememberScrollState())) {
                        CashDateGroupedLedger(items = converted.items, currency = base, base = base,
                            emptyText = S.cashEmptyPeriod, excludedRows = converted.rejected.toMap(),
                            onOpenLinkedEntry = {}, onInspect = {}, onDelete = {})
                    }
                }
            }
        }
        rule.onNodeWithTag("cash_day_amount", useUnmergedTree = true).assertIsDisplayed().assertTextEquals(dayNetText(10_000L, base))
        rule.onNodeWithTag("cash_day_exclusions", useUnmergedTree = true).assertIsDisplayed().assertTextEquals(expectedNote)
        rule.onNodeWithTag("cash_row_amount_foreign", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
            .assertTextEquals(formatMoney(foreignMinor, "USD"))
        val rowNote = rule.onNodeWithTag("cash_row_exclusion_foreign", useUnmergedTree = true)
        rowNote.performScrollTo().assertIsDisplayed().assertTextEquals(expectedNote)
        val caseName = "fx_cash_row_" + cause.name.lowercase() + if (scale > 1f) "_font2" else ""
        captureFxExclusionEvidence(caseName, rule.onNodeWithTag("fx_cash_rows_capture").captureToImage().asAndroidBitmap())
        val titleLayouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithTag("cash_row_title_foreign", useUnmergedTree = true)
            .assertIsDisplayed().assertTextEquals(excluded.category)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(titleLayouts) }
        val titleLayout = titleLayouts.single()
        println("cash row scale=$scale title size=${titleLayout.size} constraint=${titleLayout.layoutInput.constraints} lines=${titleLayout.lineCount}")
        assertFalse("The note must not squeeze the transaction label", titleLayout.hasVisualOverflow)
        val noteLayouts = mutableListOf<TextLayoutResult>()
        rowNote.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(noteLayouts) }
        if (noteLayouts.single().hasVisualOverflow) {
            check(scale > 1f) { "The ordinary-font note must fit without truncation" }
            rowNote.performClick()
            val full = rule.onNodeWithTag("cash_exclusion_full", useUnmergedTree = true)
            full.assertIsDisplayed().assertTextEquals(expectedNote)
            captureFxExclusionEvidence(caseName + "_full", full.captureToImage().asAndroidBitmap())
        }
    }

    @Test fun aRowThatCouldNotConvertWithARateKeepsItsAmountAndDoesNotSayNoRate() =
        verify(2_000_000L, Long.MAX_VALUE, ExclusionCause.CONVERSION_OVERFLOW, S.excludedTooLarge(S.currencyShort("USD")))

    @Test fun aRowWithoutARateKeepsItsAmountAndNamesTheMissingRate() =
        verify(null, 1_990L, ExclusionCause.NO_RATE, S.excludedNoRate(S.currencyShort("USD")))

    @Test fun longReasonDoesNotSqueezeTheTransactionAtFontScaleTwo() =
        verify(2_000_000L, Long.MAX_VALUE, ExclusionCause.CONVERSION_OVERFLOW,
            S.excludedTooLarge(S.currencyShort("USD")), scale = 2f)
}
