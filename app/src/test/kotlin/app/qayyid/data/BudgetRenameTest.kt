package app.qayyid.data

import app.qayyid.domain.Budgets
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A category rename carries the budget lines that name it, and touches nothing else.
 *
 * The second case is the one that was missing: the fold this replaced merged every line by category, so a stored budget
 * that already held two lines on one category (from a restored backup, or written before the dialog enforced one line
 * each) had those two summed by a rename that never mentioned them. It goes red on that fold and green on this one.
 */
class BudgetRenameTest {
    private val december = Budgets.Period("2026-12-01", "2026-12-31")
    private fun line(category: String, budgeted: Long) = Budgets.Line(category, budgeted, "")
    private fun budget(vararg lines: Budgets.Line) = Budgets.Budget("b1", "ميزانية الدكان", "YER", december, lines.toList())

    @Test fun theRenamedLineIsFoldedIntoTheLineAlreadyOnTheNewName() {
        val (out, moved) = Budgets.renamed(listOf(budget(line("قديم", 10_000), line("جديد", 5_000))), "قديم", "جديد")
        assertEquals(1, moved)
        assertEquals(listOf(line("جديد", 15_000)), out.single().lines)
    }

    @Test fun aPairOfDuplicatesTheBudgetAlreadyHeldIsLeftAlone() {
        val (out, moved) = Budgets.renamed(
            listOf(budget(line("بقالة", 1_000), line("بقالة", 2_000), line("قديم", 3_000))), "قديم", "جديد",
        )
        assertEquals(1, moved)
        assertEquals(listOf(line("بقالة", 1_000), line("بقالة", 2_000), line("جديد", 3_000)), out.single().lines)
    }

    @Test fun aBudgetThatNeverNamedItIsUntouchedAndNothingMoved() {
        val untouched = budget(line("بقالة", 1_000))
        val (out, moved) = Budgets.renamed(listOf(untouched), "قديم", "جديد")
        assertEquals(0, moved)
        assertEquals(listOf(untouched), out)
    }
}
