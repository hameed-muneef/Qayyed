package app.qayyid

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.printToString
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.qayyid.data.Snapshot
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import app.qayyid.ui.OneCurrencyView
import app.qayyid.ui.PeopleScreen
import app.qayyid.ui.QayyidTheme
import app.qayyid.ui.missingNote
import java.io.File
import java.io.FileOutputStream
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Where the excluded-currency note sits, at ordinary type and at large type.
 *
 * The note is a full sentence naming the currency and saying it is not in the total. Beside the amount it shares a 128.dp column, where at large
 * type it cannot be shown whole. So it moves under the row at full width - every word kept - and this case holds both placements: present and
 * inside the row at font 2.0, and beside the amount (not spanning the row) at font 1.0.
 *
 * It also writes a picture of the row at font 2.0 and prints its path, because the placement is a thing to look at, not only to measure.
 */
@RunWith(AndroidJUnit4::class)
class PeopleRowNotePlacementTest {
    @get:Rule val rule = createComposeRule()

    private val name = "علي"

    @After fun reset() = OneCurrencyView.clear()

    private fun snap(): Snapshot {
        val party = PartyEntity("p", name, null, true, true, null, 1L)
        val entry = LedgerEntryEntity(
            "d1", "R-d1", "DEBT", "p", Side.PAYABLE.name, "USD", 5_000L, 5_000L, "2026-12-01", null, null, 1L, null, null, "t",
        )
        return Snapshot(null, listOf("YER", "USD"), listOf(party), listOf(entry))
    }

    /** Two people, so a case can prove the second row is still reachable once rows take their own height. */
    private fun snapTwo(): Snapshot {
        val a = PartyEntity("p", name, null, true, true, null, 1L)
        val b = PartyEntity("q", "سالم", null, true, true, null, 2L)
        val e1 = LedgerEntryEntity(
            "d1", "R-d1", "DEBT", "p", Side.PAYABLE.name, "USD", 5_000L, 5_000L, "2026-12-01", null, null, 1L, null, null, "t",
        )
        val e2 = LedgerEntryEntity(
            "d2", "R-d2", "DEBT", "q", Side.RECEIVABLE.name, "YER", 7_000L, 7_000L, "2026-12-02", null, null, 2L, null, null, "t",
        )
        return Snapshot(null, listOf("YER", "USD"), listOf(a, b), listOf(e1, e2))
    }

    /** USD has no rate typed, so its row is the one the note speaks about. */
    private fun show(fontScale: Float) {
        OneCurrencyView.base = "YER"
        val snapshot = snap()
        rule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                QayyidTheme { Box(Modifier.fillMaxSize()) { PeopleScreen(snapshot, {}, { _, _ -> }) } }
            }
        }
    }

    private fun showTwo(fontScale: Float) {
        OneCurrencyView.base = "YER"
        val snapshot = snapTwo()
        rule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                QayyidTheme { Box(Modifier.fillMaxSize()) { PeopleScreen(snapshot, {}, { _, _ -> }) } }
            }
        }
    }

    private fun note() = missingNote(listOf("USD"))!!

    /**
     * Evidence for a failing placement, written where CI pulls it: the whole semantics tree, the measured node's own bounds, and the chain
     * of its ancestors. It answers the question a bare bounds comparison cannot - whether the node the text matcher returned is the note
     * inside this row, or a different node elsewhere on the screen that happens to carry the same words.
     */
    private fun dumpTree(tag: String, row: androidx.compose.ui.geometry.Rect, note: androidx.compose.ui.geometry.Rect) {
        val node = rule.onNodeWithText(note(), useUnmergedTree = true).fetchSemanticsNode()
        val chain = generateSequence(node) { it.parent }.map { n ->
            val t = n.config.getOrNull(SemanticsProperties.TestTag)
            val txt = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("|")
            "id=" + n.id + " tag=" + t + " text=" + txt + " bounds=" + n.boundsInRoot
        }.toList()
        val out = StringBuilder()
        out.appendLine("== " + tag)
        out.appendLine("row bounds: " + row)
        out.appendLine("note bounds: " + note)
        out.appendLine("-- the node the matcher returned, and its ancestors --")
        chain.forEach { out.appendLine(it) }
        out.appendLine("-- whole tree --")
        out.appendLine(rule.onRoot(useUnmergedTree = true).printToString(maxDepth = 40))
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        val pfds = ua.executeShellCommandRw("dd of=/data/local/tmp/qscreens/" + tag + ".txt")
        android.os.ParcelFileDescriptor.AutoCloseOutputStream(pfds[1]).use { it.write(out.toString().toByteArray()) }
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfds[0]).use { it.readBytes() }
        println("TREE " + tag + ": " + out)
    }

    @Test fun atLargeTypeTheNoteIsUnderTheRowAndInsideIt() {
        show(2.0f)
        // A node clipped out of a scrolling viewport reports the same empty rect as a node measured to nothing: Rect(0,0,0,0). So the question
        // "is the note drawn" is asked where the merchant asks it - after the list has scrolled to it. At 2.0 the search field, the filter
        // chips and the sort chips take 384 of the 640px screen and the list keeps 117px, which is less than one row at twice the type; the
        // row is taller than the viewport and the list scrolls, so the note is out of view until it is scrolled to (run 49422429409: the note
        // carried its full sentence and reported 0,0,0,0 under a row that ended 57px below the list's bottom edge).
        val beforeNote = rule.onNodeWithText(note(), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val beforeRow = rule.onNodeWithTag("person_row_" + name).fetchSemanticsNode().boundsInRoot
        val list = rule.onNodeWithTag("people_list_column").fetchSemanticsNode().boundsInRoot
        rule.onNodeWithTag("people_list_column").performScrollToNode(hasText(note()))
        val row = rule.onNodeWithTag("person_row_" + name).fetchSemanticsNode().boundsInRoot
        // Unmerged: the row merges its children's text into its own node, so the merged matcher returns the ROW and its bounds are the row's.
        // That is why these two cases failed on run 49388409156 - the dump showed note bounds identical to row bounds, node #1377, the row.
        val noteNode = rule.onNodeWithText(note(), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        println("NOTE at 2.0: list " + list + ", row before scroll " + beforeRow + ", note before scroll " + beforeNote + ", row after scroll " + row + ", note after scroll " + noteNode)
        dumpTree("people_row_tree_font2", row, noteNode)
        // "Drawn" is geometry, not presence: run 49399466857's dump showed this node composed with bounds 0,0,0,0 - a note the merchant
        // cannot see, over a total it says is short. So: a real height, its own text fully laid out, and inside the row that holds it.
        assertTrue("the note has no height at 2.0: " + noteNode, noteNode.height > 0f)
        assertTrue("the note has no width at 2.0: " + noteNode, noteNode.width > 0f)
        val noteLayout = rule.onNodeWithText(note(), useUnmergedTree = true).textLayout()
        assertFalse("the note's own text is clipped at 2.0: " + noteLayout, noteLayout.hasVisualOverflow)
        assertTrue(
            "the note's text is ellipsised at 2.0 on line(s) " + (0 until noteLayout.lineCount).filter { noteLayout.isLineEllipsized(it) },
            (0 until noteLayout.lineCount).none { noteLayout.isLineEllipsized(it) },
        )
        assertTrue(
            "the note is " + noteNode.height + "px tall, less than one 11.sp line needs at this scale",
            noteNode.height >= with(rule.density) { 11.sp.toPx() },
        )
        assertTrue("the note starts inside the row", noteNode.left >= row.left - 1f)
        assertTrue("and ends inside it, so nothing is clipped", noteNode.right <= row.right + 1f)
        assertTrue("it sits under the row, not beside the amount", noteNode.top > row.top + 1f)
        assertTrue("the note is not on screen after scrolling to it: " + noteNode + " in the list " + list, noteNode.top >= list.top - 1f && noteNode.bottom <= list.bottom + 1f)
        assertTrue("the row grew to hold it: note bottom " + noteNode.bottom + ", row bottom " + row.bottom, noteNode.bottom <= row.bottom + 1f)
        assertTrue(
            "and it is given the row's width to wrap in, not the amount column's",
            noteNode.width > row.width / 2f,
        )
        // A picture, because this is a thing to look at.
        val bitmap = rule.onNodeWithTag("person_row_" + name).captureToImage().asAndroidBitmap()
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)
        val file = File(dir, "people_row_font_2.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("SCREENSHOT people row at font 2.0: " + file.absolutePath)
    }

    /**
     * Every text on this screen, at the largest system text, has to have been laid out: a node with words and no size is a sentence the
     * merchant cannot read, and the money notes are exactly the sentences that matter most. One pass rather than one picture at a time.
     */
    @Test fun noTextOnThePeopleScreenIsMeasuredToNothingAtLargeType() {
        show(2.0f)
        val collapsed = mutableListOf<String>()
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
            val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("|")?.trim()
            val b = n.boundsInRoot
            if (!text.isNullOrEmpty() && (b.width <= 0f || b.height <= 0f)) {
                // The chain as well as the node: which container measured it to nothing is the question, and a bare id does not answer it.
                val chain = generateSequence(n) { it.parent }.map { p ->
                    "id=" + p.id + " tag=" + p.config.getOrNull(SemanticsProperties.TestTag) + " bounds=" + p.boundsInRoot
                }.toList()
                collapsed += "id=" + n.id + " text=" + text + " bounds=" + b + " chain: " + chain.joinToString(" <- ")
            }
            n.children.forEach { walk(it) }
        }
        walk(rule.onRoot(useUnmergedTree = true).fetchSemanticsNode())
        // A node scrolled out of the list's viewport reports the same empty rect as a node measured to nothing, so each one is asked again
        // once the list has scrolled to it. Only a sentence that is still empty with itself on screen is one the merchant cannot read.
        val still = collapsed.filter { entry ->
            val text = entry.substringAfter("text=").substringBefore(" bounds=").substringBefore("|").trim()
            val reached = runCatching { rule.onNodeWithTag("people_list_column").performScrollToNode(hasText(text)) }.isSuccess
            val after = if (reached) rule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes()
                .map { it.boundsInRoot }.firstOrNull { it.width > 0f && it.height > 0f } else null
            println("SWEEP at 2.0: \"" + text + "\" scrolled to it: " + reached + ", bounds there: " + after)
            after == null
        }
        assertTrue("text laid out to nothing at 2.0: " + still.joinToString(" | "), still.isEmpty())
    }

    /**
     * The rest of the list is still reachable at large text. The large-text path gives every row its own height, so rows can push the list past
     * the screen - which is fine only if the merchant can still scroll to the others.
     */
    @Test fun theSecondRowIsReachableByScrollingAtLargeType() {
        showTwo(2.0f)
        val list = rule.onNodeWithTag("people_list_column").fetchSemanticsNode().boundsInRoot
        rule.onNodeWithTag("people_list_column").performScrollToNode(hasTestTag("person_row_سالم"))
        val second = rule.onNodeWithTag("person_row_سالم").fetchSemanticsNode().boundsInRoot
        val visible = minOf(second.bottom, list.bottom) - maxOf(second.top, list.top)
        assertTrue("the second row is not reachable: it shows " + visible + "px inside the list " + list + " (row " + second + ")", visible > 0f)
    }

    /**
     * The large-text path is scoped to large text. At ordinary type the LazyColumn is what draws the list, and the scrolling Column does not
     * exist at all - a property of the screen rather than a comment about it.
     */
    @Test fun ordinaryTypeStillUsesTheLazyList() {
        show(1.0f)
        assertTrue("the lazy list is not what draws the people list at ordinary type", rule.onAllNodes(hasTestTag("people_list")).fetchSemanticsNodes().isNotEmpty())
        assertTrue("the large-text column was used at ordinary type", rule.onAllNodes(hasTestTag("people_list_column")).fetchSemanticsNodes().isEmpty())
    }

    /** What the text actually laid out as: the only thing that tells a whole sentence from a clipped one. */
    private fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.first()
    }

    @Test fun atOrdinaryTypeTheNoteStaysBesideTheAmount() {
        show(1.0f)
        val row = rule.onNodeWithTag("person_row_" + name).fetchSemanticsNode().boundsInRoot
        // Unmerged: the row merges its children's text into its own node, so the merged matcher returns the ROW and its bounds are the row's.
        // That is why these two cases failed on run 49388409156 - the dump showed note bounds identical to row bounds, node #1377, the row.
        val noteNode = rule.onNodeWithText(note(), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        dumpTree("people_row_tree_font1", row, noteNode)
        assertTrue("the note is drawn at all", noteNode.width > 0f)
        assertTrue("it stays inside the row", noteNode.right <= row.right + 1f)
        // Beside the amount, not spanning the row - stated by width rather than by side, because the screen is RTL: at font 1.0 the note
        // sits in the LEFT half (bounds 56..184 inside a row 20..300), and a "left > centre" test written for an LTR layout calls that a
        // failure. What the placement means is that the note gets the amount column's width, not the row's.
        assertTrue(
            "and it shares the amount column rather than spanning the row (note " + noteNode.width + "px wide, row " + row.width + "px)",
            noteNode.width < row.width / 2f,
        )
    }
}
