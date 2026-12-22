package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.CollectionFilter
import app.qayyid.domain.RemindToday
import app.qayyid.domain.Side
import app.qayyid.ui.ageBadgeText
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two questions the collections screens ask, kept apart:
 *
 *  - "how old is this money" - the age bucket, which reads the day the debt was written and never the due date;
 *  - "is this debt late" - CollectionRule, which reads the due date when the debt has one.
 *
 * Fateh's review asked for coverage of a due-date debt on aging and collections, the settled row's badge, and a party in two currencies
 * whose activity in one must not move the other's row.
 */
class CollectionsCoverageTest {
    private val today = LocalDate.parse("2026-12-01")

    private fun party(id: String, name: String) = PartyEntity(id, name, null, true, false, null, 1L)

    private fun entry(id: String, type: String, partyId: String, amt: Long, date: String, currency: String = "YER",
                      due: String? = null, reverses: String? = null) =
        LedgerEntryEntity(id, "R-$id", type, partyId, Side.RECEIVABLE.name, currency, amt,
            if (type == "PAYMENT") -amt else amt, date, due, null, 1L, reverses, null, "t")

    @Test
    fun aDueDateDoesNotChangeTheAgeBucket() {
        // Written 100 days ago, due in a month: the money is old, and aging says so. What the due date changes is whether the debt is LATE,
        // which is a different question asked by a different rule.
        val es = listOf(entry("d1", "DEBT", "old", 40_000, "2026-08-23", due = "2027-01-01"))
        val s = Snapshot(null, listOf("YER"), listOf(party("old", "قديم")), es)

        val buckets = s.agingReport(Side.RECEIVABLE, "YER", today).buckets.map { it.amountMinor }
        assertEquals("over 90 days, whatever the due date says", 40_000L, buckets[3])
        assertEquals(0L, buckets[0] + buckets[1] + buckets[2])

        // And it is not late: the due date is in the future, so no reminder tile lists him and no rule calls him overdue.
        val rows = s.collection(today, CollectionFilter.Filter())
        val row = rows.single()
        assertEquals("the row's age is its own figure", 100L, row.oldestDays)
        val groups = RemindToday.groups(listOf(RemindToday.Row(row.partyId, row.name, row.phone, row.currency, row.openMinor, row.oldestDays, row.openDebts)), 30, today)
        assertTrue("old but not due is not late", groups.isEmpty())
    }

    @Test
    fun aDueDateThatHasPassedMakesANewDebtLateWhileItsAgeStaysSmall() {
        val es = listOf(entry("d1", "DEBT", "new", 10_000, "2026-11-25", due = "2026-11-28"))
        val s = Snapshot(null, listOf("YER"), listOf(party("new", "جديد")), es)
        val row = s.collection(today, CollectionFilter.Filter()).single()

        assertEquals("six days old: the bucket is the first one", 0L, s.agingReport(Side.RECEIVABLE, "YER", today).buckets[1].amountMinor)
        assertEquals(6L, row.oldestDays)
        val groups = RemindToday.groups(listOf(RemindToday.Row(row.partyId, row.name, row.phone, row.currency, row.openMinor, row.oldestDays, row.openDebts)), 30, today)
        assertEquals("and it is late, because its due date has passed", listOf("جديد"), groups.single().rows.map { it.name })
    }

    @Test
    fun aSettledRowCarriesNoAgeAndThereforeNoBadge() {
        // Owed 5,000 and paid exactly 5,000: nothing open, so the row has no age at all - the -1 sentinel - and the badge helper answers
        // null instead of drawing «اليوم» on a customer who owes nothing.
        val es = listOf(
            entry("n1", "DEBT", "settled", 5_000, "2026-09-01"),
            entry("n2", "PAYMENT", "settled", 5_000, "2026-11-20"),
        )
        val s = Snapshot(null, listOf("YER"), listOf(party("settled", "مسدد")), es)
        val row = s.collection(today, CollectionFilter.Filter(status = CollectionFilter.Status.SETTLED)).single()

        assertEquals(-1L, row.oldestDays)
        assertNull("a settled row shows no age badge", ageBadgeText(row.oldestDays))
        assertTrue("and no reminder lists him", RemindToday.groups(
            listOf(RemindToday.Row(row.partyId, row.name, row.phone, row.currency, row.openMinor, row.oldestDays, row.openDebts)), 30, today).isEmpty())
    }
}
