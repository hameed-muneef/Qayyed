package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.entryOrder
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The ledger screen and the statement must not disagree about the order of one day's rows.
 *
 * The screen used to sort by the entry date alone, which is stable, so same-day rows kept whatever order the book
 * happened to hold them in. That is the insertion order in a normal book, but a restore or a shared-box import inserts
 * rows in the file's order, so the screen could list a day differently from the statement the merchant sends.
 */
class LedgerScreenOrderTest {
    private fun entry(id: String, day: String, written: Long, ref: String) = LedgerEntryEntity(
        id = id, reference = ref, type = "DEBT", partyId = "p1", side = "RECEIVABLE", currency = "YER",
        amountMinor = 100L, effectMinor = 100L, entryDate = day, dueDate = null, description = null,
        createdAt = written, reversesEntryId = null, correctionOfId = null, actor = "owner",
    )

    /** Inserted in an order that is not the writing order: written second, then first, then third. */
    private val rows = listOf(
        entry("b", "2026-03-09", 200L, "Q-2"),
        entry("a", "2026-03-09", 100L, "Q-1"),
        entry("c", "2026-03-09", 300L, "Q-3"),
    )

    @Test fun theOldSortLeftTheDayInInsertionOrder() {
        val old = rows.sortedByDescending { it.entryDate }
        assertEquals("sorting by the date alone cannot separate one day's rows", listOf("b", "a", "c"), old.map { it.id })
    }

    @Test fun theScreenUsesTheStatementsOrderNewestFirst() {
        val screen = rows.sortedWith(entryOrder.reversed()).map { it.id }
        val statement = rows.sortedWith(StatementExport.rowOrder).map { it.id }
        assertEquals("the newest written row leads the screen", listOf("c", "b", "a"), screen)
        assertEquals("and the screen is the statement read backwards", statement.reversed(), screen)
    }

    @Test fun twoRowsWrittenInTheSameMomentFallBackToTheReferenceNotTheInsertion() {
        val same = listOf(
            entry("z", "2026-03-09", 500L, "Q-8"),
            entry("y", "2026-03-09", 500L, "Q-9"),
        )
        // Insertion order is z then y and the references are Q-8 then Q-9, so reference order is the opposite of insertion
        // order: only a comparator that reads the reference can put y first.
        assertEquals(listOf("y", "z"), same.sortedWith(entryOrder.reversed()).map { it.id })
    }
}
