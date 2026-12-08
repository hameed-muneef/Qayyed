package app.qayyid

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.ui.CollapsibleCard
import app.qayyid.ui.QayyidTheme
import app.qayyid.ui.SquareTileItem
import app.qayyid.ui.squareTileGrid
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * The 2-column tile row at 320dp, on the font scales the app draws it at.
 *
 * The row used to be Row(Modifier.height(IntrinsicSize.Max)), which asked a weighted child for its intrinsic height at an unbounded
 * width: a title that wraps to four lines at its real ~122px reported one line, the row came out short, and the note reserved under
 * the figure was pushed past the card's bottom edge and clipped away (run 48163036996: card_payable's note placed at y 570 under a
 * card that ends at 548). These cases put the row on a 320dp screen at density 1, the geometry the emulator reported, at font scale
 * 1.0 and 1.3 (two tiles to a row) and 1.5 (one tile to a row, the branch above 1.4), and check the two things the owner sees: the
 * cards in a pair end level, and every note is drawn inside its card with no line ellipsized.
 *
 * The tiles are real CollapsibleCards with the real note style, because the defect is the card's own height, not the row's arithmetic.
 */
@RunWith(AndroidJUnit4::class)
class PairRowTest {

    @get:Rule val rule = createComposeRule()

    /** Long enough to wrap at the width a paired tile really gets, which is what the intrinsic pass could not see. */
    private val longTitle = "المبالغ المستحقة على العملاء والموردين في نهاية الشهر الحالي"
    private val note = "الصافي: بدون سعر صرف، غير محسوب في الإجمالي"

    private fun tile(key: String): SquareTileItem = SquareTileItem(key, false) { m ->
        CollapsibleCard(
            title = longTitle,
            expanded = false,
            onToggle = {},
            modifier = m.testTag("card_" + key),
            summaryText = "١٢٣٤٠٠٠",
            summaryNote = note,
        ) { }
    }

    private fun render(fontScale: Float, tileCount: Int) {
        rule.setContent {
            QayyidTheme(dark = false) {
                CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                    Box(Modifier.width(320.dp).fillMaxHeight()) {
                        LazyColumn(Modifier.fillMaxSize()) {
                            squareTileGrid(List(tileCount) { tile(('a' + it).toString()) })
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun cardBounds(tag: String): Rect =
        rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun notesUnder(cardTag: String): List<SemanticsNode> =
        rule.onAllNodesWithTag("summary_note", useUnmergedTree = true).fetchSemanticsNodes().filter { n ->
            var p = n.parent
            var found = false
            while (p != null) {
                if (p.config.getOrNull(SemanticsProperties.TestTag) == cardTag) { found = true; break }
                p = p.parent
            }
            found
        }

    private fun layoutOf(n: SemanticsNode): TextLayoutResult {
        val out = mutableListOf<TextLayoutResult>()
        n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.firstOrNull() ?: error("no text layout for the note, so its clipping cannot be checked")
    }

    /** The note is inside its card, drawn in full, with no line ellipsized: the three things the owner can see. */
    private fun assertNoteDrawnInFull(cardTag: String) {
        val card = cardBounds(cardTag)
        val notes = notesUnder(cardTag)
        check(notes.isNotEmpty()) { cardTag + ": no note under this card, so nothing was checked" }
        for (n in notes) {
            val b = n.boundsInRoot
            check(b.width > 0f && b.height > 0f) { cardTag + ": the note is not drawn at all, bounds " + b + ", card " + card }
            check(b.top >= card.top - 0.5f && b.bottom <= card.bottom + 0.5f && b.left >= card.left - 0.5f && b.right <= card.right + 0.5f) {
                cardTag + ": the note is outside its card: note " + b + ", card " + card
            }
            val lr = layoutOf(n)
            check(!lr.didOverflowHeight) {
                cardTag + ": the note is clipped: " + lr.lineCount + " line(s) drawn, didOverflowHeight=" + lr.didOverflowHeight
            }
            for (i in 0 until lr.lineCount) {
                check(!lr.isLineEllipsized(i)) { cardTag + ": note line " + i + " of " + lr.lineCount + " (0-based) is ellipsized" }
            }
            check(lr.lineCount <= 3) { cardTag + ": the note took " + lr.lineCount + " lines, the cap is 3" }
        }
    }

    private fun assertLevel(first: String, second: String) {
        val a = cardBounds(first)
        val b = cardBounds(second)
        check(abs(a.top - b.top) <= 0.5f && abs(a.bottom - b.bottom) <= 0.5f) {
            first + " and " + second + " are not level: " + a + " against " + b
        }
        check(abs(a.width - b.width) <= 0.5f) { first + " and " + second + " are not the same width: " + a + " against " + b }
    }

    @Test fun twoTilesAtFontScaleOneAreLevelWithBothNotesDrawn() {
        render(fontScale = 1.0f, tileCount = 2)
        assertLevel("card_a", "card_b")
        assertNoteDrawnInFull("card_a")
        assertNoteDrawnInFull("card_b")
    }

    @Test fun twoTilesAtFontScaleOnePointThreeAreLevelWithBothNotesDrawn() {
        render(fontScale = 1.3f, tileCount = 2)
        assertLevel("card_a", "card_b")
        assertNoteDrawnInFull("card_a")
        assertNoteDrawnInFull("card_b")
    }

    @Test fun aTrailingSingleTileKeepsThePairedWidthAndItsNoteIsDrawn() {
        render(fontScale = 1.0f, tileCount = 3)
        assertLevel("card_a", "card_b")
        assertNoteDrawnInFull("card_a")
        assertNoteDrawnInFull("card_b")
        val paired = cardBounds("card_a")
        val single = cardBounds("card_c")
        check(abs(paired.width - single.width) <= 0.5f) {
            "a lone tile is not the width of a paired one: " + single + " against " + paired
        }
        check(single.top >= paired.bottom - 0.5f) { "the lone tile is not on its own row: " + single + " against " + paired }
        assertNoteDrawnInFull("card_c")
    }

    @Test fun atFontScaleOnePointFiveEachTileTakesTheWholeRowAndEveryNoteIsDrawn() {
        render(fontScale = 1.5f, tileCount = 2)
        // Above font scale 1.4 the grid draws one tile per row, full width: that branch must stay as it was, and the note must still
        // be drawn in full there.
        val a = cardBounds("card_a")
        val b = cardBounds("card_b")
        check(a.width >= 300f) { "at font scale 1.5 a tile takes the whole 320dp row: card_a width " + a.width }
        check(abs(a.width - b.width) <= 0.5f) { "the two full-width tiles differ: " + a + " against " + b }
        check(b.top >= a.bottom - 0.5f) { "the tiles are not stacked one per row: " + a + " then " + b }
        assertNoteDrawnInFull("card_a")
        assertNoteDrawnInFull("card_b")
    }
}
