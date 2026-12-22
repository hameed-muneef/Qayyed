package app.qayyid.ui

import app.qayyid.categoryDeleteRefusal
import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Deleting a category is refused while anything still names it, and the sentence says which thing and how many.
 *
 * A budget line naming the category survived the delete: the line then spends 0 all period and reads «0 / 200,000» against a
 * category the cashbook no longer offers, while a rename rewrites the lines (main's sweep, 22 Dec 2026). Both counts are held here,
 * in the build job, two minutes after a push.
 */
class CategoryDeleteRefusalTest {

    @Test fun aCategoryWithRowsIsRefusedWithTheNumberOfRows() {
        assertEquals(S.cashCategoryInUse(3), categoryDeleteRefusal(entries = 3, budgetLines = 0))
        // Rows come first: the sentence he has read since 17 Dec 2026, even when a line also names the category.
        assertEquals(S.cashCategoryInUse(2), categoryDeleteRefusal(entries = 2, budgetLines = 5))
    }

    @Test fun aCategoryABudgetLineNamesIsRefusedWithTheNumberOfLines() {
        assertEquals(S.cashCategoryInUseByBudget(1), categoryDeleteRefusal(entries = 0, budgetLines = 1))
        assertEquals(S.cashCategoryInUseByBudget(4), categoryDeleteRefusal(entries = 0, budgetLines = 4))
    }

    @Test fun aCategoryNothingNamesIsDeleted() {
        assertNull(categoryDeleteRefusal(entries = 0, budgetLines = 0))
    }
}
