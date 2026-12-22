package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A date that cannot be read is unknown, not today.
 *
 * It used to become LocalDate.now(), so a damaged row was a debt entered that morning: it sat in 0-30, never looked overdue, and its amount was
 * counted as if it had just been written. Now it has its own bucket, it carries no badge, and - the assertion that matters most - the total the
 * merchant reads still includes its amount.
 */
class UnknownDateAgingTest {
    private val today = LocalDate.of(2026, 1, 10)

    private fun party() = PartyEntity("p", "علي", null, true, true, null, 1L)

    private fun debt(id: String, date: String, amount: Long) =
        LedgerEntryEntity(id, "D-$id", "DEBT", "p", Side.RECEIVABLE.name, "YER", amount, amount, date, null, null, 1L, null, null, "t")

    private fun snap(vararg e: LedgerEntryEntity) = Snapshot(null, listOf("YER"), listOf(party()), e.toList())

    @Test fun aDamagedDateIsNotZeroDaysOldAndLandsInItsOwnBucket() {
        val s = snap(debt("d1", "not-a-date", 5_000L))
        assertEquals("nothing lands in 0-30 for a date that cannot be read", listOf(0L, 0L, 0L, 0L), s.agingReport(Side.RECEIVABLE, "YER", today).buckets.map { it.amountMinor })
        val report = s.agingReport(Side.RECEIVABLE, "YER", today)
        assertEquals(5_000L, report.unknown.amountMinor)
        assertEquals(listOf("p"), report.unknown.customers.map { it.partyId })
        assertEquals("and it is not in any of the four aged buckets", 0L, report.buckets.sumOf { it.amountMinor })
    }

    @Test fun theTotalTheMerchantReadsStillIncludesIt() {
        val s = snap(debt("d1", "not-a-date", 5_000L), debt("d2", "2026-01-01", 3_000L))
        val report = s.agingReport(Side.RECEIVABLE, "YER", today)
        assertEquals("the readable debt is in 0-30", 3_000L, report.buckets[0].amountMinor)
        assertEquals("the damaged one is unknown", 5_000L, report.unknown.amountMinor)
        assertEquals("and the total is both of them, not the readable one alone", 8_000L, report.totalMinor)
        assertEquals(report.buckets.sumOf { it.amountMinor } + report.unknown.amountMinor, report.totalMinor)
    }

    @Test fun aDamagedDateCarriesNoRepaymentBadge() {
        val s = snap(debt("d1", "not-a-date", 5_000L))
        val r = s.repayment("p", "YER", today)
        assertNull("no age, so no state: the row draws no badge", r.state)
        assertNull(r.oldestOpenDays)
    }

    @Test fun aReadableDateBehavesExactlyAsBefore() {
        val s = snap(debt("d1", "2025-12-01", 5_000L))
        val report = s.agingReport(Side.RECEIVABLE, "YER", today)
        assertEquals(0L, report.unknown.amountMinor)
        assertEquals(5_000L, report.buckets[1].amountMinor) // 40 days: 31-60
        assertEquals(5_000L, report.totalMinor)
        assertTrue("a readable date still has an age", (s.repayment("p", "YER", today).oldestOpenDays ?: -1L) >= 0L)
    }
}
