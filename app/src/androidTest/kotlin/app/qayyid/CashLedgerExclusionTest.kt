package app.qayyid

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Text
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
import app.qayyid.ui.CashLedgerExclusionNote
import app.qayyid.ui.ExclusionCause
import app.qayyid.ui.OneCurrencyView
import app.qayyid.ui.QayyidTheme
import app.qayyid.ui.cashRowsInBase
import app.qayyid.ui.dayNetText
import app.qayyid.ui.formatMoney
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test

class CashLedgerExclusionTest {
    @get:Rule val rule = createComposeRule()
    @After fun reset() = OneCurrencyView.clear()

    // The generic overflow Boolean can be true for fractional width even when every letter is drawn. For RTL,
    // Compose's line positions also start at the paragraph's right edge: an absolute edge is not the line width.
    // Check the line spans, final text position and ellipsis, then check the node's visible bounds independently.
    private fun clipped(layout: TextLayoutResult): Boolean {
        val last = layout.lineCount - 1
        check(last >= 0) { "No line was laid out" }
        val bounds = (0..last).map { line ->
            listOf(layout.getLineLeft(line), layout.getLineTop(line), layout.getLineRight(line), layout.getLineBottom(line))
        }
        val ellipsized = (0..last).any { layout.isLineEllipsized(it) }
        val missingText = layout.getLineEnd(last) < layout.layoutInput.text.length
        val outside = bounds.any { (left, top, right, bottom) ->
            right - left > layout.size.width + 1f || top < -1f || bottom > layout.size.height + 1f
        }
        println("cash ledger text geometry: ellipsized=$ellipsized, missingText=$missingText, outside=$outside, size=${layout.size}, lines=$bounds")
        return ellipsized || missingText || outside
    }

    private fun assertLedgerTitleFits(layout: TextLayoutResult) {
        assertFalse("The note must not squeeze the transaction label", clipped(layout))
    }

    private fun verify(case: String, rate: Long?, foreignMinor: Long, cause: ExclusionCause, scale: Float = 1f, expectStack: Boolean = false) {
        val name = S.currencyShort("USD")
        val expectedNote = if (rate == null) S.excludedNoRate(name) else S.excludedTooLarge(name)
        val dayNote = if (rate == null) S.dayExcludedNoRate(name) else S.dayExcludedTooLarge(name)
        val base = "YER"
        val included = CashItem("base", CashKind.INCOME, CashSource.MANUAL, S.cashIncomeWord, base, 10_000L, "2026-12-01")
        val excluded = included.copy(id = "foreign", currency = "USD", amountMinor = foreignMinor, category = "بضاعة مستوردة")
        rate?.let { OneCurrencyView.putRate("USD", it) }
        val converted = cashRowsInBase(listOf(included, excluded), base)
        assertEquals(listOf(included, excluded), converted.items)
        assertEquals(listOf(excluded to cause), converted.rejected)
        if (rate != null) {
            assertFalse(expectedNote.contains(S.noRateShort))
            assertFalse(dayNote.contains(S.noRateShort))
        }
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
        rule.onNodeWithTag("cash_day_exclusions", useUnmergedTree = true).assertIsDisplayed().assertTextEquals(dayNote)
        rule.onNodeWithTag("cash_row_amount_foreign", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
            .assertTextEquals(formatMoney(foreignMinor, "USD"))
        val stack = rule.onNodeWithTag("cash_row_stacked_foreign", useUnmergedTree = true)
        if (expectStack) stack.assertExists() else stack.assertDoesNotExist()
        val rowNote = rule.onNodeWithTag("cash_row_exclusion_foreign", useUnmergedTree = true)
        rowNote.performScrollTo().assertIsDisplayed().assertTextEquals(expectedNote)
        val caseName = "fx_cash_row_" + case + if (scale > 1f) "_font2" else ""
        captureFxExclusionEvidence(caseName, rule.onNodeWithTag("fx_cash_rows_capture").captureToImage().asAndroidBitmap())
        val titleLayouts = mutableListOf<TextLayoutResult>()
        val title = rule.onNodeWithTag("cash_row_title_foreign", useUnmergedTree = true)
            .assertIsDisplayed().assertTextEquals(excluded.category)
        title.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(titleLayouts) }
        val titleNode = title.fetchSemanticsNode()
        val frame = titleNode.layoutInfo.coordinates.size
        val visible = titleNode.boundsInRoot
        assertTrue("The viewport must not clip the title", visible.width >= frame.width - 1f && visible.height >= frame.height - 1f)
        val titleLayout = titleLayouts.single()
        println("cash row scale=$scale title size=${titleLayout.size} constraint=${titleLayout.layoutInput.constraints} lines=${titleLayout.lineCount}")
        assertLedgerTitleFits(titleLayout)
        val noteLayouts = mutableListOf<TextLayoutResult>()
        rowNote.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(noteLayouts) }
        if (clipped(noteLayouts.single())) {
            check(scale > 1f) { "The ordinary-font note must fit without truncation" }
            rowNote.performClick()
            val full = rule.onNodeWithTag("cash_exclusion_full", useUnmergedTree = true)
            full.assertIsDisplayed().assertTextEquals(expectedNote)
            captureFxExclusionEvidence(caseName + "_full", full.captureToImage().asAndroidBitmap())
        }
    }

    @Test fun aRowWithoutARateKeepsItsAmountAndNamesTheMissingRate() =
        verify("no_rate", null, 1_990L, ExclusionCause.NO_RATE)

    @Test fun aMissingRateRowKeepsItsTitleAndAmountAtFontScaleTwo() =
        verify("no_rate", null, 1_990L, ExclusionCause.NO_RATE, scale = 2f, expectStack = true)

    @Test fun aRowThatCouldNotConvertWithARateKeepsItsAmountAndDoesNotSayNoRate() =
        verify("conversion_overflow", Long.MAX_VALUE, 2_000_000L, ExclusionCause.CONVERSION_OVERFLOW)

    @Test fun aConversionOverflowRowKeepsItsTitleAndAmountAtFontScaleTwo() =
        verify("conversion_overflow", Long.MAX_VALUE, 2_000_000L, ExclusionCause.CONVERSION_OVERFLOW,
            scale = 2f, expectStack = true)

    @Test fun anExtremeAmountStacksBeforeTakingWidthFromTheTitle() =
        verify("extreme_amount", 2_000_000L, Long.MAX_VALUE, ExclusionCause.CONVERSION_OVERFLOW, expectStack = true)

    @Test fun longReasonDoesNotSqueezeTheTransactionAtFontScaleTwo() =
        verify("extreme_amount", 2_000_000L, Long.MAX_VALUE, ExclusionCause.CONVERSION_OVERFLOW,
            scale = 2f, expectStack = true)

    @Test fun clippingAssertionRejectsAnEllipsizedTitleAndAcceptsTheSameTitleAtFullWidth() {
        val narrow = mutableStateOf(true)
        rule.setContent {
            QayyidTheme {
                Text("بضاعة مستوردة", fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(if (narrow.value) 40.dp else 220.dp).testTag("title_control"))
            }
        }
        val title = rule.onNodeWithTag("title_control", useUnmergedTree = true).assertIsDisplayed()
        fun layout(): TextLayoutResult {
            val layouts = mutableListOf<TextLayoutResult>()
            title.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts.single()
        }
        val cut = layout()
        assertTrue("the deliberately narrow title must actually be ellipsized", cut.isLineEllipsized(0))
        val expectedFailure = assertThrows(AssertionError::class.java) { assertLedgerTitleFits(cut) }
        assertEquals("The note must not squeeze the transaction label", expectedFailure.message)
        println("Negative control at 40dp: ${expectedFailure.javaClass.simpleName}: ${expectedFailure.message}")
        captureFxExclusionEvidence("fx_title_control_ellipsized", title.captureToImage().asAndroidBitmap())
        rule.runOnIdle { narrow.value = false }
        assertLedgerTitleFits(layout())
        println("Positive control at 220dp: the same title passed the same assertion")
        captureFxExclusionEvidence("fx_title_control_full", title.captureToImage().asAndroidBitmap())
    }

    @Test fun aClippedTwoLineNoteOpensTheCompleteSentenceAtFontScaleTwo() {
        val note = S.excludedTooLarge(S.currencyShort("USD"))
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                QayyidTheme {
                    Box(Modifier.width(160.dp)) {
                        CashLedgerExclusionNote(note, Color.Black, 11.sp, Modifier.testTag("fx_tap_preview"))
                    }
                }
            }
        }
        val preview = rule.onNodeWithTag("fx_tap_preview", useUnmergedTree = true).assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        preview.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals("the preview may use at most two lines", 2, layout.lineCount)
        assertTrue("this narrow fixture must need the full-text fallback", layout.isLineEllipsized(1))
        preview.performClick()
        val full = rule.onNodeWithTag("cash_exclusion_full", useUnmergedTree = true)
        full.assertIsDisplayed().assertTextEquals(note)
        captureFxExclusionEvidence("fx_cash_row_font2_tap_full", full.captureToImage().asAndroidBitmap())
    }
}
