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

    /**
     * The card's over-income sentence, and the three states in which it must not be drawn (audit and main, 22 Dec 2026): no income
     * recorded yet, a plan at or under the income, and a period that has ended.
     */
    @Test fun theOverIncomeSentenceNeedsIncomeAPlanAboveItAndALivePeriod() {
        assertTrue(showsOverIncomeWarning(incomeMinor = 10_000L, budgetedMinor = 12_000L, ended = false))
        // No income recorded yet is not a plan above its income: on the first day of a period that would be every budget.
        assertFalse(showsOverIncomeWarning(incomeMinor = 0L, budgetedMinor = 12_000L, ended = false))
        // A plan at the income, or under it, is not above it.
        assertFalse(showsOverIncomeWarning(incomeMinor = 12_000L, budgetedMinor = 12_000L, ended = false))
        assertFalse(showsOverIncomeWarning(incomeMinor = 12_000L, budgetedMinor = 11_000L, ended = false))
        // An ended period is a record, not a plan.
        assertFalse(showsOverIncomeWarning(incomeMinor = 10_000L, budgetedMinor = 12_000L, ended = true))
    }
}
