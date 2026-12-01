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

    private fun type(vararg keys: String) = keys.forEach { k -> rule.onNodeWithTag(if (k == ".") "key_dot" else "key_$k").performClick() }

    @Test fun fixedTotalStaysVisibleWhileTheDebtListScrolls() {
        show(view(12))
        rule.onNodeWithTag("alloc_list").performScrollToNode(hasTestTag("alloc_debt_d12"))
        rule.onNodeWithTag("alloc_fixed_total").assertIsDisplayed()
        rule.onNodeWithTag("alloc_save").assertIsDisplayed()
        rule.onNodeWithTag("alloc_full").assertIsDisplayed()
    }

    @Test fun fixedTotalAndButtonsSurviveFontScale2() {
        show(view(12), fontScale = 2.0f)
        rule.onNodeWithTag("alloc_fixed_total").assertIsDisplayed()
        rule.onNodeWithTag("alloc_distributed_value").assertIsDisplayed()
        rule.onNodeWithTag("alloc_save").assertIsDisplayed()
        rule.onNodeWithTag("alloc_full").assertIsDisplayed()
    }

    @Test fun overThePaymentDisablesSaveAndSaysWhy() {
        show(view(1)) // debt room is huge; the payment is the binding limit
        type("9", "9", "9", "9", "9", "9") // 999,999.00 >> 1,500.00
        rule.onNodeWithTag("alloc_save").assertIsNotEnabled()
        rule.onNodeWithTag("alloc_reason").assertIsDisplayed().assertTextEquals("OVER_PAYMENT")
    }

    @Test fun overADebtsRoomDisablesSaveAndSaysWhy() {
        // debt d1 has only 100.00 of room; typing 500.00 stays under the payment but breaks the room
        val lines = listOf(
            PaymentAllocations.DebtLine("d1", "D-000001", "2026-01-01", 10_000, 10_000, 0),
            PaymentAllocations.DebtLine("d2", "D-000002", "2026-01-02", 1_000_000, 1_000_000, 0),
        )
        show(PaymentAllocations.View(entry("p1", "P-000001", "PAYMENT", 150_000, "2026-03-01"), false, lines, 0, 150_000))
        type("5", "0", "0")
        rule.onNodeWithTag("alloc_save").assertIsNotEnabled()
        rule.onNodeWithTag("alloc_reason").assertIsDisplayed().assertTextEquals("OVER_DEBT")
    }

    @Test fun everythingLeftAtZeroShowsTheRemainderNote() {
        show(view(3)) // nothing typed: the whole payment is unallocated
        rule.onNodeWithTag("alloc_remainder_note").assertIsDisplayed()
        rule.onNodeWithTag("alloc_save").assertIsEnabled() // an all-zero save is legal: every row is dropped
    }

    @Test fun noRemainderShowsNoNoteAndReasonDisappearsWhenFixed() {
        show(view(1, paymentMinor = 500_00))
        type("5", "0", "0") // exactly the payment
        rule.onNodeWithTag("alloc_remainder_note").assertDoesNotExist()
        rule.onNodeWithTag("alloc_reason").assertDoesNotExist()
        rule.onNodeWithTag("alloc_save").assertIsEnabled()
        type("9") // 5009.00 > 500.00: the reason appears
        rule.onNodeWithTag("alloc_reason").assertIsDisplayed()
        rule.onNodeWithTag("alloc_save").assertIsNotEnabled()
        rule.onNodeWithTag("key_back").performClick(); rule.onNodeWithTag("key_back").performClick(); rule.onNodeWithTag("key_back").performClick(); rule.onNodeWithTag("key_back").performClick()
        rule.onNodeWithTag("alloc_reason").assertDoesNotExist() // cleared back to zero: note returns, no reason
        rule.onNodeWithTag("alloc_remainder_note").assertIsDisplayed()
    }

    @Test fun reversedPaymentIsReadOnly() {
        show(view(2, seeded = mapOf("d1" to 50_000), reversed = true))
        rule.onNodeWithTag("alloc_reversed_note").assertIsDisplayed()
        rule.onNodeWithTag("alloc_save").assertIsNotEnabled()
        type("1") // typing is ignored while read-only
        rule.onNodeWithTag("alloc_value_d2").assertTextEquals("0")
    }
}
