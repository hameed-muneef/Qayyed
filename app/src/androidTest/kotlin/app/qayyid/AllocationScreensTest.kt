package app.qayyid

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.unit.Density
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
 * Labels are passed in English here; the Arabic strings are named in AllocationScreens.kt's header.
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
                        view = v, partyName = "Ali", busy = false, errorText = null,
                        title = "Allocate payment", distributedLabel = "Distributed", remainingLabel = "Unallocated",
                        debtOpenLabel = "Debt left", exceedsPaymentText = "OVER_PAYMENT", exceedsDebtText = "OVER_DEBT",
                        onSave = {}, onBack = {},
                    )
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
        // Evidence is not coverage: the list must actually hold all twelve rows, each with its own remaining figure. Without this the
        // case is a picture that passes while the list stops at the third row.
        rule.onNodeWithTag("alloc_list").performScrollToNode(hasTestTag("alloc_debt_d12"))
        rule.expectTagShown("alloc_debt_d12", "allocation")
        // The remaining figure is drawn on the row's second line, and the row is what carries it. «alloc_value_» is the amount the
        // merchant TYPES for that debt - empty until he does - so reading it read the wrong node: it said [0] for an untouched row and
        // [500] for one already part-paid, and the case looked like a screen that was not seeding its debts (run 49245278888).
        rule.onNodeWithTag("alloc_debt_d12").assertTextContains(app.qayyid.ui.formatMoneyEquivalent(1_000_000L, "YER"))
    }

    @Test fun screenshotSmallProfilePartlyDistributed() {
        show(view(12, seeded = mapOf("d1" to 50_000L, "d2" to 30_000L)))
        shot("alloc_small_partly")
        // The two partly distributed rows must show what is LEFT of each debt, which is the figure the merchant reads: 1,000.00 minus
        // 500.00 on the first row and minus 300.00 on the second. A picture alone passes with both rows showing their whole amount.
        rule.onNodeWithTag("alloc_debt_d1").assertTextContains(app.qayyid.ui.formatMoneyEquivalent(950_000L, "YER"))
        rule.onNodeWithTag("alloc_debt_d2").assertTextContains(app.qayyid.ui.formatMoneyEquivalent(970_000L, "YER"))
    }

    @Test fun screenshotSmallProfileFont2() {
        show(view(12), fontScale = 2.0f)
        shot("alloc_small_font2")
        // At the largest system text the fixed block must still sit above the list rather than grow over it: an overlap here is the
        // merchant's total covering the rows he is allocating to.
        val fixed = rule.onNodeWithTag("alloc_fixed_total").fetchSemanticsNode().boundsInRoot
        val list = rule.onNodeWithTag("alloc_list").fetchSemanticsNode().boundsInRoot
        check(fixed.bottom <= list.top + 1f) { "at 2.0 the fixed block overlaps the debt list: fixed=" + fixed + " list=" + list }
    }

    @Test fun fixedTotalStaysVisibleWhileTheDebtListScrolls() {
        show(view(12))
        val before = rule.onNodeWithTag("alloc_fixed_total").fetchSemanticsNode().boundsInRoot
        rule.onNodeWithTag("alloc_list").performScrollToNode(hasTestTag("alloc_debt_d12"))
        // The list has to have moved, or nothing was tested: the last row is on screen and the first one has left the viewport. It is a
        // plain scrollable Column, not a lazy list, so the first row stays in the semantics tree after it scrolls out - asserting it GONE
        // was asserting something the widget cannot do (run 49245278888). What the merchant sees is that it is above the list's top.
        rule.expectTagShown("alloc_debt_d12", "allocation")
        val listTop = rule.onNodeWithTag("alloc_list").fetchSemanticsNode().boundsInRoot.top
        val firstRow = rule.onNodeWithTag("alloc_debt_d1").fetchSemanticsNode().boundsInRoot
        check(firstRow.bottom <= listTop + 1f) { "the first debt row is still inside the list after scrolling to the last one: row=" + firstRow + " listTop=" + listTop }
        // ...and the fixed block must still be exactly where it was, drawn.
        val after = rule.onNodeWithTag("alloc_fixed_total").fetchSemanticsNode().boundsInRoot
        check(after == before) { "the fixed total moved with the debt list: " + before + " -> " + after }
        rule.expectTagShown("alloc_fixed_total", "allocation")
        rule.expectTagShown("alloc_save", "allocation")
        rule.expectTagShown("alloc_full", "allocation")
    }

    @Test fun fixedTotalAndButtonsSurviveFontScale2() {
        show(view(12), fontScale = 2.0f)
        rule.expectTagShown("alloc_fixed_total", "allocation")
        rule.expectTagShown("alloc_distributed_value", "allocation")
        rule.expectTagShown("alloc_save", "allocation")
        rule.expectTagShown("alloc_full", "allocation")
        // Presence is not survival: at 2.0 the fixed block must still sit above the list and the first row must still be a row.
        val fixed = rule.onNodeWithTag("alloc_fixed_total").fetchSemanticsNode().boundsInRoot
        val list = rule.onNodeWithTag("alloc_list").fetchSemanticsNode().boundsInRoot
        check(fixed.bottom <= list.top + 1f) { "at 2.0 the fixed block overlaps the debt list: fixed=" + fixed + " list=" + list }
        rule.expectTagShown("alloc_debt_d1", "allocation")
        check(rule.onNodeWithTag("alloc_debt_d1").fetchSemanticsNode().boundsInRoot.height > 0f) { "at 2.0 the first debt row has no height" }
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
        rule.expectTagShown("alloc_reason", "allocation"); rule.expectTextIs("alloc_reason", "OVER_PAYMENT", "allocation")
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
        rule.expectTagShown("alloc_reason", "allocation"); rule.expectTextIs("alloc_reason", "OVER_DEBT", "allocation")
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
