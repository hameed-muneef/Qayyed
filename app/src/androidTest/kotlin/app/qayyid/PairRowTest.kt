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
 * The tile grid at 320dp on the font scales the app draws it at, and the note under a card's figure.
 *
 * Four cases, and they stay four. Font scale 1.0 is the default scale the requirement is stated at, so a pair of cards ending level
 * with both notes drawn is asserted there whatever one night's run happens to catch: a run that showed the row change catching nothing
 * says nothing about whether the requirement is asserted at the default scale. 1.3 is a live defect, and it is still live with the
 * built-in row in place. 1.5 is the branch that draws one tile per row, and the trailing case is the width a lone tile keeps.
 *
 * The tiles are real CollapsibleCards with the real note style, on a 320dp screen at density 1, the geometry the emulator reports.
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

    private var lastFontScale = 1f

    private fun render(fontScale: Float, tileCount: Int) {
        lastFontScale = fontScale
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
        rule.oneNodeWithTag(tag, "pair row", unmerged = true).boundsInRoot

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
            // Every number that decides the clip: the density the composition ran at, the slot the note was given, the height the
            // paragraph really took, and the line boxes it drew. "1 line(s) drawn, didOverflowHeight=true" alone cannot say whether the
            // slot was short of the paragraph by a fraction of a pixel or by a whole line.
            val boxes = (0 until lr.lineCount).joinToString(",") { lr.getLineTop(it).toString() + ".." + lr.getLineBottom(it) }
            val where = " | fontScale=" + lastFontScale + " density=1.0 constraints=" + lr.layoutInput.constraints +
                " noteSize=" + n.size + " paraHeight=" + lr.multiParagraph.height + " lineCount=" + lr.lineCount +
                " lineBoxes=" + boxes + " maxLines=" + lr.layoutInput.maxLines + " text=" + lr.layoutInput.text
            check(!lr.didOverflowHeight) {
                cardTag + ": the note is clipped: " + lr.lineCount + " line(s) drawn, didOverflowHeight=" + lr.didOverflowHeight + where
            }
            for (i in 0 until lr.lineCount) {
                check(!lr.isLineEllipsized(i)) { cardTag + ": note line " + i + " of " + lr.lineCount + " (0-based) is ellipsized" }
            }
            // The slot has to hold the three lines the note may draw, measured against the line boxes it really drew: a reserve that
            // leaves the font scale out keeps the slot at 39px while a line grows to 20px, and that is a clip with no clipped text in
            // it, which the overflow flag alone reported as "1 line drawn" and nothing else.
            val lineBox = if (lr.lineCount > 0) lr.getLineBottom(0) - lr.getLineTop(0) else 0f
            // Written on every pass, not only on failure: what the overflow flag was actually reading (the layout's own size against
            // the paragraph, or the paragraph reporting that it exceeded) has to be a fact from the artifact, not an inference.
            android.util.Log.w("QayyidNoteSlot", cardTag + " fontScale=" + lastFontScale + " slot=" + n.size.height +
                " lrSize=" + lr.size + " paraHeight=" + lr.multiParagraph.height + " lineCount=" + lr.lineCount +
                " lineBox=" + lineBox + " didExceedMaxLines=" + lr.multiParagraph.didExceedMaxLines +
                " didOverflowHeight=" + lr.didOverflowHeight + " densityOneSlot=" + when (lastFontScale) {
                    1.0f -> 39; 1.3f -> 51; 1.5f -> 60; else -> -1
                })
            if (lineBox > 0f) {
                val threeLines = lineBox * app.qayyid.ui.NOTE_LINES.toFloat()
                // Two bounds, not one number. The slot has to cover three drawn line boxes, and it may sit at most one pixel per line
                // above them: the sp-to-dp converter and the text engine can legitimately disagree by up to a pixel on each line (17.2
                // against a drawn 17.0 at font scale 1.3, run 48193772816), so an exact 51 would fail on a device whose converter is a
                // hair generous, and a slot of 54 would pass a check that only asks for one pixel of slack in total. The line box is
                // the one the engine drew on this device at this font scale, so nothing here depends on the density or the profile;
                // a fixed 39/51/60 would only be true on a density 1.0 device.
                check(n.size.height + 0.5f >= threeLines) {
                    cardTag + ": the note's slot is shorter than the three lines it may draw: slot " + n.size.height +
                        ", one line " + lineBox + ", three lines " + threeLines
                }
                check(n.size.height <= threeLines + lineBox + 1f) {
                    cardTag + ": the note's slot is more than a pixel a line over three drawn lines: slot " + n.size.height +
                        ", one line " + lineBox + ", three lines " + threeLines
                }
            }
            check(lr.lineCount <= app.qayyid.ui.NOTE_LINES) { cardTag + ": the note took " + lr.lineCount + " lines, the cap is " + app.qayyid.ui.NOTE_LINES }
        }
    }

    /** Both cards of a pair sit on the same top and bottom edge and are the same width: level, not merely side by side. */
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
