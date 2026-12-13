package app.qayyid

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.ui.CollapsibleCard
import app.qayyid.ui.QayyidTheme
import app.qayyid.ui.SummaryLine
import app.qayyid.ui.SummaryCard
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What a card draws when it carries more than one currency. The Home cards print one line per currency instead of one
 * currency's figure standing in for the whole book, and this is the assertion that the card actually draws them: the lines
 * on the face, in the caller's order, with the overflow marker beside them, and no single figure next to them.
 *
 * It is a test of the card, not of the month card or the cashbook card: those two pass the lines in, and the arithmetic that
 * builds the lines is not exercised here. Said plainly in the defect table for that reason.
 */
@RunWith(AndroidJUnit4::class)
class SummaryLinesTest {
    @get:Rule val rule = createComposeRule()

    @Test fun anEmptySummaryDoesNotInventACurrencylessAmount() {
        rule.setContent {
            QayyidTheme {
                SummaryCard("Summary", emptyList(), Color.Black, Color.White)
            }
        }
        rule.onNodeWithText("—", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("0", useUnmergedTree = true).assertDoesNotExist()
    }

    private fun show(lines: List<SummaryLine>?, more: String?, text: String?) {
        rule.setContent {
            QayyidTheme {
                Column {
                    CollapsibleCard(
                        title = "ملخص هذا الشهر",
                        expanded = false,
                        onToggle = {},
                        summaryText = text,
                        summaryLines = lines,
                        summaryMore = more,
                    ) { }
                }
            }
        }
    }

    @Test
    fun aCardWithTwoCurrenciesDrawsBothLinesAndNoTotalBesideThem() {
        show(
            listOf(
                SummaryLine("\u20661,200\u2069", Color(0xFF6EE7B7)),
                SummaryLine("\u2066300\u2069", Color(0xFFFCA5A5)),
            ),
            more = null,
            // A caller that passes both must still see the lines only: the figure is what the lines replace.
            text = "\u20661,500\u2069",
        )
        // assertExists, not assertIsDisplayed: this host has no size of its own, so the card is laid out but off the visible
        // area, and "displayed" would be a claim about the test host rather than about the card.
        rule.onNodeWithTag("summary_line_0", useUnmergedTree = true).assertExists().assertTextEquals("\u20661,200\u2069")
        rule.onNodeWithTag("summary_line_1", useUnmergedTree = true).assertExists().assertTextEquals("\u2066300\u2069")
        rule.onNodeWithTag("summary_line_2", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("\u20661,500\u2069", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun theCurrenciesTheCardIsNotShowingAreCountedNotDropped() {
        show(
            listOf(SummaryLine("\u20661,200\u2069", Color(0xFF6EE7B7))),
            more = "+2",
            text = null,
        )
        rule.onNodeWithTag("summary_line_0", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("summary_more", useUnmergedTree = true).assertExists().assertTextEquals("+2")
    }

    @Test
    fun aSingleCurrencyCardDrawsItsFigureAndNoLine() {
        show(lines = null, more = null, text = "\u20661,200\u2069")
        rule.onNodeWithTag("summary_line_0", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag("summary_more", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("\u20661,200\u2069", useUnmergedTree = true).assertExists()
    }
}
