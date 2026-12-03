package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Test

/** Rows of one day come out by the moment they were made and then by their reference, whatever their random ids are. */
class StatementRowOrderTest {
    private fun debt(id: String, ref: String, created: Long, date: String = "2026-01-10") =
        LedgerEntryEntity(id, ref, "DEBT", "c", Side.RECEIVABLE.name, "YER", 100L, 100L, date, null, null, created, null, null, "t", "")

    private val parties = listOf(PartyEntity("c", "c", null, true, false, null, 1L))

    @Test fun twoBooksHoldingTheSameRowsWithDifferentIdsAgree() {
        // the ids sort the opposite way to the references
        val first = listOf(debt("z1", "D-000001", 10L), debt("a2", "D-000002", 20L), debt("m3", "D-000003", 20L))
        // the same rows in another book: other ids, other insertion order
        val second = listOf(debt("b3", "D-000003", 20L), debt("c1", "D-000001", 10L), debt("a2", "D-000002", 20L))
        fun refs(rows: List<LedgerEntryEntity>): List<String> {
            val ids = StatementExport.ledgerOf(Snapshot(null, listOf("YER"), parties, rows)).entries.map { it.id }
            return ids.map { id -> rows.first { it.id == id }.reference }
        }
        val expected = listOf("D-000001", "D-000002", "D-000003")
        assertEquals(expected, refs(first))
        assertEquals(expected, refs(second))
    }

    @Test fun theDateStillComesFirst() {
        val rows = listOf(debt("a", "D-000009", 1L, "2026-01-11"), debt("b", "D-000010", 99L, "2026-01-09"))
        assertEquals(listOf("D-000010", "D-000009"), rows.sortedWith(StatementExport.rowOrder).map { it.reference })
    }
}
