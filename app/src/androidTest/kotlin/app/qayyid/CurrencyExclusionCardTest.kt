package app.qayyid

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import app.qayyid.ui.CollapsibleCard
import app.qayyid.ui.CurrencyExclusion
import app.qayyid.ui.ExclusionCause
import app.qayyid.ui.OneCurrencyView
import app.qayyid.ui.QayyidTheme
import app.qayyid.ui.cardExclusionNotes
import app.qayyid.ui.formatMoney
import app.qayyid.ui.totalInBase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CurrencyExclusionCardTest {
    @get:Rule val rule = createComposeRule()
    @After fun reset() = OneCurrencyView.clear()

    private fun verify(
        baseMinor: Long,
        foreignMinor: Long,
        rate: Long?,
        cause: ExclusionCause,
        expectedNote: String,
    ) {
        rate?.let { OneCurrencyView.putRate("USD", it) }
        val figure = totalInBase(listOf("YER" to baseMinor, "USD" to foreignMinor), "YER")
        assertEquals(baseMinor, figure.sumMinor)
        assertEquals(listOf(CurrencyExclusion("USD", cause)), figure.exclusions)
        val note = cardExclusionNotes(figure.exclusions)
        if (rate != null) {
            assertTrue(figure.missing.isEmpty())
            assertFalse(note.orEmpty().contains(S.noRateShort))
        }
        rule.setContent {
            QayyidTheme {
                Box(Modifier.width(150.dp).testTag("fx_total_capture")) {
                    CollapsibleCard(title = S.totalCustomerDebt, expanded = false, onToggle = {},
                        summaryText = formatMoney(figure.sumMinor, "YER"), summaryExclusions = note,
                        topAligned = true) {}
                }
            }
        }
        val amount = rule.onNodeWithTag("summary_amount", useUnmergedTree = true)
        val explanation = rule.onNodeWithTag("summary_exclusions", useUnmergedTree = true)
        amount.assertIsDisplayed().assertTextEquals(formatMoney(baseMinor, "YER"))
        explanation.assertIsDisplayed().assertTextEquals(expectedNote)
        val layouts = mutableListOf<TextLayoutResult>()
        explanation.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue("Exclusion text must fit in the card", layouts.isNotEmpty() && layouts.none { it.hasVisualOverflow })
        val a = amount.getUnclippedBoundsInRoot()
        val b = explanation.getUnclippedBoundsInRoot()
        assertTrue("Exclusion must follow the amount, with no other line between them", b.top >= a.bottom && b.top - a.bottom <= 5.dp)
        captureFxExclusionEvidence("fx_total_" + cause.name.lowercase(),
            rule.onNodeWithTag("fx_total_capture").captureToImage().asAndroidBitmap())
    }

    @Test fun missingRateNamesTheCurrencyBesideTheAmount() =
        verify(10_000L, 5_000L, null, ExclusionCause.NO_RATE, S.excludedNoRate(S.currencyShort("USD")))

    @Test fun conversionOverflowNamesTheCurrencyWithoutClaimingNoRate() =
        verify(10_000L, Long.MAX_VALUE, 2_000_000L, ExclusionCause.CONVERSION_OVERFLOW,
            S.excludedTooLarge(S.currencyShort("USD")))

    @Test fun sumOverflowNamesTheCurrencyWithoutClaimingNoRate() =
        verify(Long.MAX_VALUE - 10L, 100L, 1_000_000L, ExclusionCause.SUM_OVERFLOW,
            S.excludedTooLarge(S.currencyShort("USD")))
}

internal fun captureFxExclusionEvidence(name: String, bitmap: android.graphics.Bitmap) {
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    val bytes = ByteArrayOutputStream().also { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    automation.executeShellCommand("mkdir -p /data/local/tmp/qscreens").close()
    val output = automation.executeShellCommandRw("dd of=/data/local/tmp/qscreens/$name.png")
    android.os.ParcelFileDescriptor.AutoCloseOutputStream(output[1]).use { it.write(bytes) }
    android.os.ParcelFileDescriptor.AutoCloseInputStream(output[0]).use { it.readBytes() }
}
