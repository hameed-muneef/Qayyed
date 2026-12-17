package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A reset drops every custom category at once, so it answers to the same rule a single delete does: a category that live
 * entries still name is not dropped, and the screen is told how many entries would lose their name.
 */
class CashbookResetGuardTest {
    private fun entry(id: String, kind: CashKind, category: String) =
        CashEntry(id, kind, category, "YER", 1_000, "2026-12-01")

    private fun snapshot(vararg entries: CashEntry, expense: List<String>) = CashbookSnapshot(
        entries = entries.toList(), expenseCats = expense, mode = Mode.BUSINESS,
    )

    /** A category the reset keeps, so a case about custom ones is not accidentally about a default one. */
    private val kept = CashbookSnapshot.DEFAULT_EXPENSE_CATS.first()

    @Test fun aCustomCategoryWithEntriesIsCountedAndBlocksTheReset() {
        val snap = snapshot(entry("e1", CashKind.EXPENSE, "بقالة"), entry("e2", CashKind.EXPENSE, "بقالة"), expense = listOf(kept, "بقالة"))
        assertEquals(listOf("بقالة" to 2), snap.categoriesAResetWouldDrop(CashKind.EXPENSE))
    }

    @Test fun aCustomCategoryNoEntryNamesDoesNotBlockTheReset() {
        val snap = snapshot(entry("e1", CashKind.EXPENSE, kept), expense = listOf(kept, "بقالة"))
        assertTrue(snap.categoriesAResetWouldDrop(CashKind.EXPENSE).isEmpty())
    }

    @Test fun aCategoryOfTheOtherKindDoesNotBlockTheReset() {
        val snap = snapshot(entry("i1", CashKind.INCOME, "بقالة"), expense = listOf(kept, "بقالة"))
        assertTrue(snap.categoriesAResetWouldDrop(CashKind.EXPENSE).isEmpty())
    }
}
