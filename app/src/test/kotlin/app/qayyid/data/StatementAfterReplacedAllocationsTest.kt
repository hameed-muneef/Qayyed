package app.qayyid.data

import app.qayyid.database.AllocationEntity
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Saving the distribution screen again voids the payment's rows and writes new ones with a new creation time. A statement
 * for an earlier period must not change because of that: the old row was created inside the period and voided after it,
 * so [Snapshot.wallet] still counts it, and the new row (created after the period) is left out. This pins that.
 */
class StatementAfterReplacedAllocationsTest {
    private fun at(day: String) = java.time.LocalDate.parse(day).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun entry(id: String, type: String, amt: Long, date: String) =
        LedgerEntryEntity(id, "R-$id", type, "c", Side.RECEIVABLE.name, "YER", amt,
            if (type == "PAYMENT") -amt else amt, date, null, null, 1L, null, null, "t", "")

    @Test fun anEarlierPeriodReadsTheSameAfterTheDistributionIsSavedAgain() {
        val entries = listOf(
            entry("d1", "DEBT", 60_000L, "2026-03-01"),
            entry("d2", "DEBT", 40_000L, "2026-03-05"),
            entry("p", "PAYMENT", 40_000L, "2026-03-06"),
        )
        // the merchant placed the whole payment on the later debt in March; in December he saved the same placement again
        val old = AllocationEntity("a1", "p", "d2", 40_000L, at("2026-03-06"), at("2026-12-10"))
        val fresh = AllocationEntity("a2", "p", "d2", 40_000L, at("2026-12-10"), null)
        val parties = listOf(PartyEntity("c", "c", null, true, false, null, 1L))

        val before = Snapshot(null, listOf("YER"), parties, entries, listOf(AllocationEntity("a1", "p", "d2", 40_000L, at("2026-03-06"), null)))
        val after = Snapshot(null, listOf("YER"), parties, entries, listOf(old, fresh))

        // the placement on d2 is the statement's truth: d1 stays open in full
        val expected = listOf("2026-03-01" to 60_000L)
        assertEquals(expected, before.wallet("c", Side.RECEIVABLE, "YER", "2026-03-31").openDebts)
        assertEquals(expected, after.wallet("c", Side.RECEIVABLE, "YER", "2026-03-31").openDebts)
    }
}
