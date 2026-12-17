package app.qayyid.data

import app.qayyid.database.KeyWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Deleting a category the rows still name, at the store, not only at the screen that asks first.
 *
 * The screen counts and refuses with a number, but a count at the screen is not a guard: the store is what every other
 * path writes through. Without the guard the category left the list while its entries kept the name, so the filter and
 * the add form stopped offering it and every total still carried it.
 */
class CashbookCategoryDeleteTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Plain : KeyWrapper {
        override fun wrap(plain: ByteArray): ByteArray = plain
        override fun unwrap(blob: ByteArray): ByteArray = blob
    }

    private fun store(d: File) = CashbookStore(CashbookFiles(d, Plain(), null, base = "cashbook", mode = Mode.BUSINESS), Plain())

    @Test fun aCategoryAnEntryCarriesIsRefusedAndOneNothingNamesGoes() {
        val d = tmp.newFolder()
        val s = store(d)
        s.addCategory(CashKind.EXPENSE, "بقالة")
        s.addCategory(CashKind.EXPENSE, "مستلزمات")
        s.addEntry(CashKind.EXPENSE, "بقالة", "YER", 5_000, "2026-12-01", null)
        // A cancelled row still carries the name on the book's own feed, so it still counts here: the rule is about the
        // name being on a row, not about the row still counting in a total.
        s.addEntry(CashKind.EXPENSE, "بقالة", "YER", 1_000, "2026-12-02", null)
        val cancelled = s.snapshot().entries.first { it.category == "بقالة" && it.amountMinor == 1_000L }.id
        s.deleteEntry(cancelled)

        val refused = s.removeCategory(CashKind.EXPENSE, "بقالة")
        assertTrue("the category left the list while an entry still carried its name", refused.categoriesFor(CashKind.EXPENSE).contains("بقالة"))
        assertEquals(2, refused.entries.count { it.category == "بقالة" })

        // The guard is about the name being on a row: a category nothing names goes as it always did.
        val gone = s.removeCategory(CashKind.EXPENSE, "مستلزمات")
        assertFalse("a category no entry named was refused", gone.categoriesFor(CashKind.EXPENSE).contains("مستلزمات"))
    }

    @Test fun theResetLeavesTheListExactlyAsItWasWhileACustomCategoryHasAnEntry() {
        val d = tmp.newFolder()
        val s = store(d)
        s.addCategory(CashKind.EXPENSE, "بقالة")
        s.addEntry(CashKind.EXPENSE, "بقالة", "YER", 5_000, "2026-12-01", null)
        val before = s.snapshot().categoriesFor(CashKind.EXPENSE)

        val after = s.resetCategories(CashKind.EXPENSE)
        assertEquals("the reset changed the list while a custom category still had an entry", before, after.categoriesFor(CashKind.EXPENSE))
        assertEquals(1, after.entries.count { it.category == "بقالة" })
    }

    @Test fun theResetGoesThroughWhenNoCustomCategoryHasAnEntry() {
        val d = tmp.newFolder()
        val s = store(d)
        s.addCategory(CashKind.EXPENSE, "مستلزمات")

        val after = s.resetCategories(CashKind.EXPENSE)
        assertFalse("a custom category with no entries survived the reset", after.categoriesFor(CashKind.EXPENSE).contains("مستلزمات"))
        assertEquals(after.defaultsFor(CashKind.EXPENSE), after.categoriesFor(CashKind.EXPENSE))
    }

    @Test fun theResetIsRefusedForTheSameReasonAndSaysHowManyEntries() {
        val d = tmp.newFolder()
        val s = store(d)
        s.addCategory(CashKind.EXPENSE, "بقالة")
        s.addEntry(CashKind.EXPENSE, "بقالة", "YER", 5_000, "2026-12-01", null)
        s.addEntry(CashKind.EXPENSE, "بقالة", "YER", 2_500, "2026-12-02", null)

        assertEquals(listOf("بقالة" to 2), s.resetWouldDropInUse(CashKind.EXPENSE))
        val refused = s.resetCategories(CashKind.EXPENSE)
        assertTrue("the reset dropped a custom category two live entries still named", refused.categoriesFor(CashKind.EXPENSE).contains("بقالة"))
    }
}
