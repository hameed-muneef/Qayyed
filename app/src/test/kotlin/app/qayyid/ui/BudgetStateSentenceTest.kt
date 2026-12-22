package app.qayyid.ui

import app.qayyid.Strings as S
import app.qayyid.domain.Budgets
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The card's state sentence, in the order the facts matter.
 *
 * The rule was enforced in the screen and had no case behind it: the one case that touched it also edited the budget's period, and
 * it went red four times for reasons of its own before it was deleted. These assertions run in the build job, two minutes after a
 * push, which is the loop that keeps a rule like this from drifting back.
 */
class BudgetStateSentenceTest {

    /** An ended period says it is over before it says anything about the money, rows or no rows. */
    @Test fun anEndedPeriodSaysSoBeforeItSaysAnythingElse() {
        assertEquals(
            S.budgetStateEnded,
            budgetStateSentence(ended = true, counted = false, state = Budgets.State.NOT_STARTED, elapsedPermille = 1000),
        )
        assertEquals(
            S.budgetStateEnded,
            budgetStateSentence(ended = true, counted = true, state = Budgets.State.OVER, elapsedPermille = 1000),
        )
    }

    /** A live period in a currency with no rows says there are no rows, not that nothing has started. */
    @Test fun aLivePeriodWithNoRowsSaysThereAreNoRows() {
        assertEquals(
            S.budgetNoRowsInCurrency,
            budgetStateSentence(ended = false, counted = false, state = Budgets.State.NOT_STARTED, elapsedPermille = 200),
        )
    }

    /** A live period that has been counted says how far through it is, and what the money is doing. */
    @Test fun aLivePeriodSaysHowFarThroughItIs() {
        val said = budgetStateSentence(ended = false, counted = true, state = Budgets.State.OVER, elapsedPermille = 400)
        assertEquals(S.budgetElapsed(400) + " · " + S.budgetStateOver, said)
        assertEquals(
            S.budgetElapsed(900) + " · " + S.budgetStateOnPace,
            budgetStateSentence(ended = false, counted = true, state = Budgets.State.ON_PACE, elapsedPermille = 900),
        )
    }
}
