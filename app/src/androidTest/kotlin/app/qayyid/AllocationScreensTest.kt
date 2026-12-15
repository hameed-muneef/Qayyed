package app.qayyid

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.data.PaymentAllocations
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.ui.QayyidTheme
import app.qayyid.ui.PaymentAllocationScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The allocation screen on small phones: the fixed total block never scrolls, save cannot be pressed
 * with an over-distribution, and the remainder note says the rest goes to the oldest debts.
 *
 * The screen is given the app's own strings (S.allocTitle, S.allocDistributed, S.allocRemaining, S.allocDebtOpen and the two refusal
 * lines), the same ones MainActivity's call site passes. They were English placeholders here, which cost twice: every screenshot of this
 * screen showed a screen the merchant will never see, so the pictures could not be used to review the design, and the cases would have
 * stayed green if the product's Arabic copy were changed or deleted. Now the picture is the real screen and a missing string fails a case.
 * The screen takes its wording as parameters by design - AllocationScreens.kt's header names each string and where it comes from - so this
 * is the test being honest about the wiring, not a defect in the screen.
 */
@RunWith(AndroidJUnit4::class)
class AllocationScreensTest {
    @get:Rule val rule = createComposeRule()

    private fun entry(id: String, ref: String, type: String, amt: Long, date: String) =
        LedgerEntryEntity(id, ref, type, "c1", "RECEIVABLE", "YER", amt, if (type == "PAYMENT") -amt else amt, date, null, null, 1L, null, null, "t")

    /** A payment of 1,500.00 and [n] debts of 10,000.00 each, none with rows unless [seeded] says so. */
    private fun view(n: Int, paymentMinor: Long = 150_000, seeded: Map<String, Long> = emptyMap(), reversed: Boolean = false): PaymentAllocations.View {
        val lines = (1..n).map { i ->
            val id = "d$i"
            PaymentAllocations.DebtLine(id, "D-00000$i", "2026-01-%02d".format(i), 1_000_000, 1_000_000 - (seeded[id] ?: 0L), seeded[id] ?: 0L)
        }
        return PaymentAllocations.View(entry("p1", "P-000001", "PAYMENT", paymentMinor, "2026-03-01"), reversed, lines, seeded.values.sum(), paymentMinor - seeded.values.sum())
    }

    private fun show(v: PaymentAllocations.View, fontScale: Float = 1.0f) {
        rule.setContent {
            QayyidTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    PaymentAllocationScreen(
                        view = v, partyName = "علي", busy = false, errorText = null,
                        title = S.allocTitle, distributedLabel = S.allocDistributed, remainingLabel = S.allocRemaining,
                        debtOpenLabel = S.allocDebtOpen, exceedsPaymentText = S.errAllocExceedsPayment, exceedsDebtText = S.errAllocExceedsDebt,
                        onSave = {}, onBack = {},
                    )
                }
            }
        }
    }

    /** The same screen inside a fixed viewport, so a case can prove a phone size other than this emulator's own (360x800, 2.0). */
    private fun showSized(v: PaymentAllocations.View, widthDp: Int, heightDp: Int, fontScale: Float = 1.0f) {
        rule.setContent {
            QayyidTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    androidx.compose.foundation.layout.Box(Modifier.requiredSize(widthDp.dp, heightDp.dp)) {
                        PaymentAllocationScreen(
                            view = v, partyName = "علي", busy = false, errorText = null,
                            title = S.allocTitle, distributedLabel = S.allocDistributed, remainingLabel = S.allocRemaining,
                            debtOpenLabel = S.allocDebtOpen, exceedsPaymentText = S.errAllocExceedsPayment, exceedsDebtText = S.errAllocExceedsDebt,
                            onSave = {}, onBack = {},
                        )
                    }
                }
            }
        }
    }

    private fun type(vararg keys: String) = keys.forEach { k -> rule.tapTag(if (k == ".") "key_dot" else "key_$k", "allocation") }

    /** The real device screen, handed to the shell-owned folder CI pulls from: what the owner will actually see. */
    private fun shot(name: String) {
        rule.waitForIdle(); Thread.sleep(250)
        val ua = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
        val bmp = ua.takeScreenshot()
        val bytes = java.io.ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        ua.executeShellCommand("mkdir -p /data/local/tmp/qscreens").close()
        val pfds = ua.executeShellCommandRw("dd of=/data/local/tmp/qscreens/$name.png")
        android.os.ParcelFileDescriptor.AutoCloseOutputStream(pfds[1]).use { it.write(bytes) }
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfds[0]).use { it.readBytes() }
    }

    // Evidence for the merge: the small profile with a debt list long enough to scroll, as it will look to the owner.
    @Test fun screenshotSmallProfileLongList() {
        show(view(12))
        shot("alloc_small_12debts")
    }

    @Test fun screenshotSmallProfilePartlyDistributed() {
        show(view(12, seeded = mapOf("d1" to 50_000L, "d2" to 30_000L)))
        shot("alloc_small_partly")
    }

    @Test fun screenshotSmallProfileFont2() {
        show(view(12), fontScale = 2.0f)
        shot("alloc_small_font2")
    }

    /**
     * The pad and the buttons stay put while the block and the rows scroll together.
     *
     * The summary block used to be the fixed thing and the rows took the leftover height - which at the largest text was nothing at all,
     * so a merchant on large text had no debt row to allocate against. They scroll together now and the pad is what is pinned, so this
     * case asserts the invariant the screen actually has: scrolling the list moves the block, and save is still exactly where it was.
     */
    @Test fun thePadAndButtonsStayPutWhileTheBlockAndRowsScroll() {
        show(view(12))
        val saveBefore = rule.onNodeWithTag("alloc_save").fetchSemanticsNode().boundsInRoot
        val blockBefore = rule.onNodeWithTag("alloc_fixed_total").fetchSemanticsNode().boundsInRoot
        rule.onNodeWithTag("alloc_list").performScrollToNode(hasTestTag("alloc_debt_d12"))
        // The list has to have moved, or nothing was tested: the last row is on screen and the block has moved up with it.
        rule.expectTagShown("alloc_debt_d12", "allocation")
        val blockAfter = rule.onNodeWithTag("alloc_fixed_total").fetchSemanticsNode().boundsInRoot
        check(blockAfter.top < blockBefore.top) { "the block did not move with the list it now scrolls in: " + blockBefore + " -> " + blockAfter }
        rule.expectTagShown("alloc_save", "allocation")
        rule.expectTagShown("alloc_full", "allocation")
        check(rule.onNodeWithTag("alloc_save").fetchSemanticsNode().boundsInRoot == saveBefore) {
            "the save button moved with the list: " + saveBefore + " -> " + rule.onNodeWithTag("alloc_save").fetchSemanticsNode().boundsInRoot
        }
    }

    /**
     * At the largest system text a debt row is on screen and can be allocated against.
     *
     * The screen used to be the total and the pad with no debt on it at all (device screenshot, run 49245278888): the summary block
     * was fixed, the rows took the leftover height, and at 2.0 there was none left. This case is the merchant's own path at 2.0 -
     * the row is there, it takes a tap, the pad types against it, and the screen is ready to save.
     */
    @Test fun aDebtRowIsOnScreenAndTakesAnAllocationAtFontScale2() {
        show(view(12), fontScale = 2.0f)
        // Reachable is the requirement, not visible without moving: at 2.0 the summary block fills the top of the one scroll region, so
        // the merchant scrolls a little and the first row is there. Before this the list had no height at all and no scroll could reach
        // a row (run 49261947293: the row's clipped bounds were Rect(0,0,0,0) with nothing to scroll).
        // The region is a plain scrollable Column, not a lazy list, so the scroll that reaches the row is performScrollToNode on it -
        // preciseScrollTo only moves lazy lists and reported "0 lazy list(s), so nothing precise to move" (run 49271032670).
        rule.onNodeWithTag("alloc_list").performScrollToNode(hasTestTag("alloc_debt_d1"))
        rule.waitForIdle()
        rule.expectTagShown("alloc_debt_d1", "allocation")
        // On screen means inside the viewport, not merely composed: a row laid out below the fold is not reachable at 2.0 either.
        val listTop = rule.onNodeWithTag("alloc_list").fetchSemanticsNode().boundsInRoot.top
        val listBottom = rule.onNodeWithTag("alloc_list").fetchSemanticsNode().boundsInRoot.bottom
        val row = rule.onNodeWithTag("alloc_debt_d1").fetchSemanticsNode().boundsInRoot
        check(row.height > 0f && row.top >= listTop - 1f && row.bottom <= listBottom + 1f) {
            "at 2.0 the first debt row is not inside the list: row=" + row + " list=" + listTop + ".." + listBottom
        }
        rule.onNodeWithTag("alloc_debt_d1").performClick()
        type("5")
        rule.expectTextContains("alloc_value_d1", "5", "allocation", unmerged = true)
        rule.expectEnabled("alloc_save", "allocation")
    }

    /**
     * At the largest text both payment-level figures are readable, and nothing is painted over anything.
     *
     * This case used to assert only that the nodes were shown, and on run 49357259410's 2.0 picture the distributed value was drawn with
     * the line below painted over its lower half: the merchant read a label with no number under it while this case passed. Presence is
     * not visibility, so it now checks the geometry that picture got wrong - the value's bottom edge above the line below it, and its own
     * height at least what its text needs at this scale - and the text layout itself, which is what says "whole, one line, not ellipsised".
     */
    @Test fun fixedTotalAndButtonsSurviveFontScale2() {
        show(view(12), fontScale = 2.0f)
        shot("alloc_57_worst_320_font2")
        assertEverythingIsReadableAndReachable("320dp at 2.0")
    }

    /**
     * The common phone size, not the worst one: 360x800 at 2.0, the same four points.
     *
     * The 320dp case proves the screen survives the largest text on the smallest screen. This one proves a merchant with an ordinary phone
     * gets a comfortable screen - a whole debt row, not a sliver - and it fails if the layout is tuned only to the 320dp case, which is a
     * thing I would not notice from the worst-case picture alone.
     */
    @Test fun fixedTotalAndButtonsSurviveFontScale2OnACommonPhone() {
        showSized(view(12), widthDp = 360, heightDp = 800, fontScale = 2.0f)
        // No picture here: this emulator's window is 320x640, so a screenshot would show the 360x800 layout cropped and mislead the reader.
        // The four points are asserted on the layout the case actually gave the screen; the picture comes from the 320dp case.
        assertEverythingIsReadableAndReachable("360x800 at 2.0")
    }

    /**
     * The four things the owner asked to see in one picture, each as geometry rather than as the word "shown":
     * both figures whole and nothing painted over anything, at least one debt row visible inside the list, the pad and both buttons
     * fully visible, and no text shrunk to fit. Presence is not visibility: a node drawn and then painted over still reports "shown",
     * which is how two runs closed green on a broken screen (49357259410, 49369560279).
     */
    private fun assertEverythingIsReadableAndReachable(at: String) {
        // Every finding is collected and reported together: one run tells the whole state of the screen at this size, instead of the first
        // failure hiding the other three. The node fetches still throw if a node is missing entirely, which is itself the answer then.
        val problems = mutableListOf<String>()
        fun check(ok: Boolean, message: () -> String) { if (!ok) problems += message() }

        val root = rule.onNodeWithTag("alloc_root").fetchSemanticsNode().boundsInRoot
        val value = rule.onNodeWithTag("alloc_distributed_value")
        val valueBounds = value.fetchSemanticsNode().boundsInRoot
        val remaining = rule.onNodeWithTag("alloc_remaining_value").fetchSemanticsNode().boundsInRoot
        val list = rule.onNodeWithTag("alloc_list").fetchSemanticsNode().boundsInRoot
        val firstRow = rule.onNodeWithTag("alloc_debt_d1").fetchSemanticsNode().boundsInRoot
        val titleLayout = rule.onNodeWithTag("topbar_title").textLayout()

        // 1. Both figures whole, and nothing painted over anything. "Whole" is the layout's own answer: no line ellipsised and nothing cut
        // sideways. Not hasVisualOverflow, which also fires on the leading above the glyphs when includeFontPadding is off - a Text whose box
        // is the font's own height reports it while every glyph is drawn, and the 2.0 picture shows exactly that.
        // "Whole" is three properties of the layout, not one: nothing dropped for maxLines, nothing cut vertically, no line ellipsised. Those
        // are the ways a figure can lose characters - the «0 / 400» case was the third, a maxLines with clip overflow is the first, and a
        // parent that cuts it is the second.
        //
        // didOverflowWidth is deliberately NOT asserted: in this Compose version it is `size.width < multiParagraph.width`, and for any
        // wrapped text the paragraph is laid out to the constraint width, so it is true for text that is drawn whole. The run's own numbers
        // say so - the fraction at 127x45, one line, every glyph drawn, flag true (run 49414296784). didOverflowHeight has no such problem
        // and is asserted.
        fun wholeWhat(what: String, layout: TextLayoutResult) {
            // Nothing dropped for maxLines: the paragraph's own line count against the one drawn. This Compose version has no
            // didExceedMaxLines on the layout result (it did not compile), and the paragraph's count is the same fact from the same object.
            check(layout.multiParagraph.lineCount == layout.lineCount) {
                at + ": " + what + " dropped " + (layout.multiParagraph.lineCount - layout.lineCount) + " line(s) to its maxLines: " + layout
            }
            check(!layout.didOverflowHeight) { at + ": " + what + " is cut vertically: " + layout }
            val ellipsised = (0 until layout.lineCount).filter { layout.isLineEllipsized(it) }
            check(ellipsised.isEmpty()) { at + ": " + what + " is ellipsised on line(s) " + ellipsised + ": " + layout }
        }
        wholeWhat("the distributed value", value.textLayout())
        wholeWhat("the title", titleLayout)
        check(value.textLayout().lineCount in 1..2) { at + ": the distributed value broke into " + value.textLayout().lineCount + " lines" }
        check(valueBounds.bottom <= remaining.top) {
            at + ": the remaining line is painted over the distributed value (value bottom " + valueBounds.bottom + ", remaining top " + remaining.top + ")"
        }
        check(valueBounds.height >= with(rule.density) { 20.sp.toPx() }) {
            at + ": the distributed value is " + valueBounds.height + "px tall, less than its 20.sp text needs"
        }

        // 2. At least one debt row visible inside the list, by geometry: a node drawn and then scrolled out still exists.
        val visibleRowPx = minOf(firstRow.bottom, list.bottom) - maxOf(firstRow.top, list.top)
        val needRowPx = with(rule.density) { 24.dp.toPx() }
        check(visibleRowPx >= needRowPx) {
            at + ": no debt row is usable - the first row shows " + visibleRowPx + "px inside the list, less than " + needRowPx +
                "px (list=" + list + ", row=" + firstRow + ")"
        }

        // 3. The pad and both buttons fully inside the screen this case gave the composable.
        fun assertFullyVisible(tag: String, what: String) {
            val b = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            check(b.top >= root.top - 1f && b.bottom <= root.bottom + 1f && b.left >= root.left - 1f && b.right <= root.right + 1f) {
                at + ": " + what + " is not fully visible - its bounds " + b + " are not inside the screen " + root
            }
        }
        for (k in listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")) assertFullyVisible("key_" + k, "the pad's key " + k)
        assertFullyVisible("key_dot", "the pad's decimal key")
        assertFullyVisible("key_back", "the pad's backspace key")
        assertFullyVisible("alloc_save", "the save button")
        assertFullyVisible("alloc_full", "the full-amount button")

        // 4. Nothing shrunk to fit: each text is at least as tall as the size it declares, at this font scale.
        fun assertNotShrunk(tag: String, what: String, sizeSp: androidx.compose.ui.unit.TextUnit) {
            val need = with(rule.density) { sizeSp.toPx() }
            val got = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.height
            check(got >= need) { at + ": " + what + " is " + got + "px tall, less than the " + need + "px its text needs at this scale" }
        }
        assertNotShrunk("topbar_title", "the title", 17.sp)
        assertNotShrunk("alloc_remaining_value", "the remaining figure", 14.sp)

        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    /** What the text actually laid out as: the only thing that tells a whole number from a clipped one. */
    private fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.first()
    }

    /**
     * «الباقي من الدين» goes down as the merchant types for that debt.
     *
     * The row showed the debt's whole open amount plus this payment's own share, so a debt of 1,000.00 with 300.00 of it already
     * allocated from this payment read 1,000.00: the merchant watched money go onto a debt whose remaining never moved (Fateh's
     * defect 9, 13 Dec 2026).
     */
    @Test fun theDebtRowShowsWhatIsLeftAfterWhatWasAllocatedToIt() {
        show(view(1, seeded = mapOf("d1" to 30_000L)))
        rule.expectTextShown(app.qayyid.ui.formatMoneyEquivalent(970_000L, "YER"), "allocation")
        rule.expectTextGone(app.qayyid.ui.formatMoneyEquivalent(1_000_000L, "YER"), "allocation")
    }

    @Test fun overThePaymentDisablesSaveAndSaysWhy() {
        show(view(1)) // debt room is huge; the payment is the binding limit
        type("9", "9", "9", "9", "9", "9") // 999,999.00 >> 1,500.00
        rule.expectDisabled("alloc_save", "allocation")
        rule.expectTagShown("alloc_reason", "allocation"); rule.expectTextIs("alloc_reason", S.errAllocExceedsPayment, "allocation")
    }

    @Test fun overADebtsRoomDisablesSaveAndSaysWhy() {
        // debt d1 has only 100.00 of room; typing 500.00 stays under the payment but breaks the room
        val lines = listOf(
            PaymentAllocations.DebtLine("d1", "D-000001", "2026-01-01", 10_000, 10_000, 0),
            PaymentAllocations.DebtLine("d2", "D-000002", "2026-01-02", 1_000_000, 1_000_000, 0),
        )
        show(PaymentAllocations.View(entry("p1", "P-000001", "PAYMENT", 150_000, "2026-03-01"), false, lines, 0, 150_000))
        type("5", "0", "0")
        rule.expectDisabled("alloc_save", "allocation")
        rule.expectTagShown("alloc_reason", "allocation"); rule.expectTextIs("alloc_reason", S.errAllocExceedsDebt, "allocation")
    }

    @Test fun everythingLeftAtZeroShowsTheRemainderNote() {
        show(view(3)) // nothing typed: the whole payment is unallocated
        rule.expectTagShown("alloc_remainder_note", "allocation")
        rule.expectEnabled("alloc_save", "allocation") // an all-zero save is legal: every row is dropped
    }

    @Test fun noRemainderShowsNoNoteAndReasonDisappearsWhenFixed() {
        show(view(1, paymentMinor = 500_00))
        type("5", "0", "0") // exactly the payment
        rule.expectTagGone("alloc_remainder_note", "allocation")
        rule.expectTagGone("alloc_reason", "allocation")
        rule.expectEnabled("alloc_save", "allocation")
        type("9") // 5009.00 > 500.00: the reason appears
        rule.expectTagShown("alloc_reason", "allocation")
        rule.expectDisabled("alloc_save", "allocation")
        repeat(4) { rule.tapTag("key_back", "allocation") }
        rule.expectTagGone("alloc_reason", "allocation") // cleared back to zero: note returns, no reason
        rule.expectTagShown("alloc_remainder_note", "allocation")
    }

    @Test fun reversedPaymentIsReadOnly() {
        show(view(2, seeded = mapOf("d1" to 50_000), reversed = true))
        rule.expectTagShown("alloc_reversed_note", "allocation")
        rule.expectDisabled("alloc_save", "allocation")
        type("1") // typing is ignored while read-only
        // The second row sits below the fold on a small phone: scroll the list to it, then read its value.
        rule.onNodeWithTag("alloc_list").performScrollToNode(hasTestTag("alloc_debt_d2"))
        // The row is clickable, so its children merge into the row node: read the value in the unmerged tree.
        rule.expectTextIs("alloc_value_d2", "0", "allocation", unmerged = true)
    }
}
