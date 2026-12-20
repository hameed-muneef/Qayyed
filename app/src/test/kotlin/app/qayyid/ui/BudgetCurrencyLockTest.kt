package app.qayyid.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The budget dialog's currency lock, and its release.
 *
 * The lock exists because the currency decides what a typed amount means: 1,000 typed under YER and then switched to KWD
 * is stored as 1.000 KWD, and a line's amount is stored in the budget's own minor units. The release is the other half
 * and it is what had no case: a merchant who types an amount and then clears it, before any line or any spending exists,
 * gets his currency choice back. This holds the decision; the dialog reads it, so the screen and the case cannot disagree.
 */
class BudgetCurrencyLockTest {
    @Test fun aTypedAmountLocksTheCurrency() {
        assertTrue(budgetCurrencyLocked(hasSpending = false, lineCount = 0, amount = "1000"))
    }

    @Test fun clearingTheAmountReleasesItWhenNothingElseHoldsIt() {
        assertTrue(budgetCurrencyLocked(hasSpending = false, lineCount = 0, amount = "1000"))
        assertFalse("the lock stayed after the amount was cleared", budgetCurrencyLocked(hasSpending = false, lineCount = 0, amount = ""))
    }

    @Test fun spendingHoldsTheLockWhateverTheAmountFieldSays() {
        assertTrue(budgetCurrencyLocked(hasSpending = true, lineCount = 0, amount = ""))
    }

    @Test fun aLineHoldsTheLockWhateverTheAmountFieldSays() {
        assertTrue(budgetCurrencyLocked(hasSpending = false, lineCount = 1, amount = ""))
    }

    @Test fun aBlankDraftWithNothingElseIsNotLocked() {
        assertFalse(budgetCurrencyLocked(hasSpending = false, lineCount = 0, amount = "   "))
    }
}
