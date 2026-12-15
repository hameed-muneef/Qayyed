package app.qayyid.ui

import app.qayyid.data.Snapshot
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.BookSearch
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The search screen's record list, narrowed by status: the debt the merchant wrote and the cancellation of it are both found by
 * the same query, and the status chips are what tell them apart. Amount search is the same list's other half.
 *
 * Each case fails if the status reading is removed from [searchRecordHits]: the cancelled row would come back under ACTIVE, the
 * standing one under CANCELLED, and the two filters would return the same list.
 */
class SearchRecordHitsTest {
    private fun party(id: String, name: String) = PartyEntity(id, name, null, true, false, null, 1L)

    private fun entry(id: String, type: String, amount: Long, date: String, reverses: String? = null) =
        LedgerEntryEntity(id, "R-$id", type, "p1", Side.RECEIVABLE.name, "YER", amount,
            if (type == "PAYMENT") -amount else amount, date, null, "خضار", 1L, reverses, null, "t")

    // A debt, the reversal that cancels it, and a second debt that still stands: the two states a status filter has to separate.
    // A cancelled debt counts as cancelled on both rows - the row itself is cancelled by the reversal that names it, and the
    // reversal row is the cancellation - which is what the app's own "cancelled" means everywhere else.
    private val debt = entry("d1", "DEBT", 125_000, "2026-12-01")
    private val reversal = entry("r1", "REVERSAL", 125_000, "2026-12-02", reverses = "d1")
    private val standing = entry("d2", "DEBT", 125_000, "2026-12-03")
    private val snap = Snapshot(null, listOf("YER"), listOf(party("p1", "علي")), listOf(debt, reversal, standing))

    @Test fun anEmptyQueryFindsNoRecords() {
        assertTrue(searchRecordHits(snap, "", BookSearch.Status.ANY).isEmpty())
    }

    @Test fun theAmountFindsBothTheDebtAndItsCancellation() {
        val ids = searchRecordHits(snap, "1250", BookSearch.Status.ANY).map { it.id }.toSet()
        assertEquals(setOf("d1", "r1", "d2"), ids)
    }

    @Test fun activeKeepsTheStandingDebtAndDropsTheCancelledOne() {
        val ids = searchRecordHits(snap, "1250", BookSearch.Status.ACTIVE).map { it.id }.toSet()
        assertEquals(setOf("d2"), ids)
    }

    @Test fun cancelledKeepsTheCancellationAndTheDebtItCancels() {
        val ids = searchRecordHits(snap, "1250", BookSearch.Status.CANCELLED).map { it.id }.toSet()
        assertEquals(setOf("d1", "r1"), ids)
    }

    @Test fun theWordOnTheEntryStillFindsItAndTheStatusStillNarrowsIt() {
        val byWord = searchRecordHits(snap, "خضار", BookSearch.Status.CANCELLED).map { it.id }.toSet()
        assertEquals(setOf("d1", "r1"), byWord)
    }

    @Test fun theStatusChipsCarryTheAppsOwnWords() {
        val chips = searchStatusChips()
        assertEquals(listOf("all", "active", "cancelled"), chips.map { it.first })
        assertEquals(listOf(BookSearch.Status.ANY, BookSearch.Status.ACTIVE, BookSearch.Status.CANCELLED), chips.map { it.second })
        assertTrue("every chip is labelled", chips.all { it.third.isNotBlank() })
    }
}
