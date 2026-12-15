package app.qayyid.data

import app.qayyid.database.AllocationEntity
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.CollectionFilter
import app.qayyid.domain.Side
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The collection list as the app builds it from a real ledger, played through the merchant situations the owner named:
 * part payment, overpayment, two months late, two payments on the same day, a customer deleted while
 * having history, a zero balance, and a customer with an old balance and a new one.
 */
class CollectionRowsTest {
    private val today = LocalDate.parse("2026-12-01")

    private fun party(id: String, name: String, archived: Long? = null) = PartyEntity(id, name, null, true, false, archived, 1L)

    private fun entry(id: String, type: String, partyId: String, amt: Long, date: String, currency: String = "YER", reverses: String? = null) =
        LedgerEntryEntity(id, "R-$id", type, partyId, Side.RECEIVABLE.name, currency, amt,
            if (type == "PAYMENT") -amt else amt, date, null, null, 1L, reverses, null, "t")

    private val parties = listOf(
        party("saleh", "صالح"),
        party("fahd", "فهد"),
        party("omar", "عمر"),
        party("khaled", "خالد"),
        party("noura", "نورة"),
        party("yousef", "يوسف"),
        party("gone", "عميل محذوف", archived = 9L),
        party("cancelled", "عميل ملغي"),
    )

    private val entries = listOf(
        // صالح: owed 100000, paid 40000 the day before yesterday, 60000 still open, oldest debt 40 days old.
        entry("s1", "DEBT", "saleh", 100_000, "2026-10-22"),
        entry("s2", "PAYMENT", "saleh", 40_000, "2026-11-29"),
        // فهد: owed 10000, paid 13000, so he is 3000 in credit.
        entry("f1", "DEBT", "fahd", 10_000, "2026-11-10"),
        entry("f2", "PAYMENT", "fahd", 13_000, "2026-11-30"),
        // عمر: one debt 62 days old, never paid.
        entry("o1", "DEBT", "omar", 25_000, "2026-09-30"),
        // خالد: one debt, then two payments on the same day.
        entry("k1", "DEBT", "khaled", 30_000, "2026-11-11"),
        entry("k2", "PAYMENT", "khaled", 10_000, "2026-11-30"),
        entry("k3", "PAYMENT", "khaled", 10_000, "2026-11-30"),
        // نورة: owed 5000 and paid exactly 5000, so her balance is zero.
        entry("n1", "DEBT", "noura", 5_000, "2026-11-01"),
        entry("n2", "PAYMENT", "noura", 5_000, "2026-11-25"),
        // يوسف: an old debt still open plus a new one.
        entry("y1", "DEBT", "yousef", 50_000, "2026-09-02"),
        entry("y2", "DEBT", "yousef", 30_000, "2026-11-28"),
        // A deleted customer who still has history: archived, so he must not appear anywhere on the list.
        entry("g1", "DEBT", "gone", 70_000, "2026-10-01"),
        // A customer whose only entry was cancelled: nothing live, so no row.
        entry("c1", "DEBT", "cancelled", 9_000, "2026-10-05"),
        entry("c2", "REVERSAL", "cancelled", 9_000, "2026-10-06", reverses = "c1"),
    )

    private val snap = Snapshot(null, listOf("YER"), parties, entries)

    private fun rows(filter: CollectionFilter.Filter = CollectionFilter.Filter()) = snap.collection(today, filter)

    @Test
    fun partPaymentShowsTheRemainder() {
        val saleh = rows().first { it.name == "صالح" }
        assertEquals(60_000, saleh.openMinor)
        assertEquals(2, saleh.txCount)
        assertEquals(2L, saleh.lastPaymentDays)
        assertEquals(40L, saleh.oldestDays)
    }

    @Test
    fun activityInOneCurrencyDoesNotMoveTheOtherCurrencysRow() {
        // One customer, two accounts. The YER payment is from last week; the SAR debt has not moved since September. The list sorts and
        // filters on each row's own last movement, so the SAR row must stay where its own history puts it - before, one payment in YER
        // moved the SAR row up the list and made it look touched.
        val one = listOf(party("two", "صاحب عملتين"))
        val es = listOf(
            entry("t1", "DEBT", "two", 20_000, "2026-09-01", currency = "SAR"),
            entry("t2", "DEBT", "two", 30_000, "2026-11-20"),
            entry("t3", "PAYMENT", "two", 10_000, "2026-11-30"),
        )
        val s = Snapshot(null, listOf("YER", "SAR"), one, es)

        val rows = s.collection(today, CollectionFilter.Filter()).associateBy { it.currency }
        assertEquals("the SAR row is as old as its own last movement", "2026-09-01", rows.getValue("SAR").lastActivityDate)
        assertEquals("the YER row carries the payment", "2026-11-30", rows.getValue("YER").lastActivityDate)

        // And the month filter reads the row's own activity: only the YER account was touched in November.
        val november = s.collection(today, CollectionFilter.Filter(period = CollectionFilter.Period.MONTH, month = "2026-11"))
        assertEquals(listOf("YER"), november.map { it.currency })
    }

    @Test
    fun overpaymentIsZeroOwedAndCreditHeldBesideIt() {
        assertFalse(rows(CollectionFilter.Filter(status = CollectionFilter.Status.OWES)).any { it.name == "فهد" })
        val fahd = rows(CollectionFilter.Filter(status = CollectionFilter.Status.OVERPAID)).single { it.name == "فهد" }
        // Nothing open, and the 3000 the shop holds is its own figure: no minus anywhere.
        assertEquals(0, fahd.openMinor)
        assertEquals(3_000, fahd.heldMinor)
    }

    @Test
    fun openDebtIsTheRowFigureAndTheHeldCreditIsItsOwnLine() {
        // فهد owes 1000 and paid 900 by hand, and the merchant placed 500 of that payment on the debt: 500 is still
        // open, and 400 of the customer's money stays with the shop. The list shows 500 owed with 400 held beside it,
        // never one netted 100, and every surface that decides something reads the same 500.
        val one = listOf(party("fahd2", "فهد صاحب الرصيد"))
        val es = listOf(
            entry("h1", "DEBT", "fahd2", 1_000, "2026-09-15"),
            entry("h2", "PAYMENT", "fahd2", 900, "2026-11-20"),
        )
        val allocs = listOf(AllocationEntity("a1", "h2", "h1", 500, 1L, null))
        val s = Snapshot(null, listOf("YER"), one, es, allocs)

        val row = s.collection(today, CollectionFilter.Filter()).single()
        assertEquals(500, row.openMinor)
        assertEquals(400, row.heldMinor)
        assertEquals(77L, row.oldestDays) // 2026-09-15 to 2026-12-01

        // The amount filter reads the open debt: 500 is greater than 300 even though the net is 100.
        val over300 = s.collection(today, CollectionFilter.Filter(amountCmp = CollectionFilter.AmountCmp.GREATER, amountMinor = 300))
        assertEquals(listOf("فهد صاحب الرصيد"), over300.map { it.name })

        // Remind today reads the same figure and lists him.
        val groups = app.qayyid.domain.RemindToday.groups(
            s.collection(today, CollectionFilter.Filter(status = CollectionFilter.Status.OWES))
                .map { app.qayyid.domain.RemindToday.Row(it.partyId, it.name, it.phone, it.currency, it.openMinor, it.oldestDays) }, 30)
        assertEquals(listOf("فهد صاحب الرصيد"), groups.flatMap { g -> g.rows.map { it.name } })

        // The on-open alert reads the open debt through the same ledger call.
        val due = ReminderPlanner.due(s, state = { app.qayyid.domain.CollectionReminders.ReminderState() }, today = "2026-12-01", dueAfterDays = 30)
        assertEquals(listOf("فهد صاحب الرصيد"), due.map { it.name })

        // The receivables total never includes the money the shop holds; the held total is its own figure.
        assertEquals(listOf("YER" to 500L), s.openDebtsTotals())
        assertEquals(listOf("YER" to 400L), s.walletTotals())
    }

    @Test
    fun twoMonthsLateComesFirst() {
        // عمر is 62 days old and never paid; يوسف's oldest is 90 days, so يوسف is first by age and عمر second.
        val ordered = rows(CollectionFilter.Filter(status = CollectionFilter.Status.OWES))
        assertEquals(listOf("يوسف", "عمر"), ordered.take(2).map { it.name })
        assertEquals(null, ordered.first { it.name == "عمر" }.lastPaymentDays)
    }

    @Test
    fun twoPaymentsOnTheSameDayAreOneRow() {
        val khaled = rows().filter { it.name == "خالد" }
        assertEquals(1, khaled.size)
        assertEquals(10_000, khaled.single().openMinor)
        assertEquals(3, khaled.single().txCount)
        assertEquals(1L, khaled.single().lastPaymentDays) // 2026-11-30 to 2026-12-01
    }

    @Test
    fun deletedCustomerWithHistoryNeverAppears() {
        assertTrue(rows(CollectionFilter.Filter(status = null)).none { it.name == "عميل محذوف" })
        assertTrue(snap.collectionRows(today).none { it.partyId == "gone" })
        // His history is still in the ledger; only the collection list leaves him out.
        assertTrue(snap.entries.any { it.partyId == "gone" })
    }

    @Test
    fun cancelledEntriesLeaveNoRow() {
        assertTrue(snap.collectionRows(today).none { it.partyId == "cancelled" })
    }

    @Test
    fun zeroBalanceIsSettledNotOwing() {
        assertFalse(rows(CollectionFilter.Filter(status = CollectionFilter.Status.OWES)).any { it.name == "نورة" })
        val noura = rows(CollectionFilter.Filter(status = CollectionFilter.Status.SETTLED)).single { it.name == "نورة" }
        assertEquals(0, noura.openMinor)
        assertEquals(-1L, noura.oldestDays)
    }

    @Test
    fun oldBalanceAndNewBalanceSortBothWays() {
        val byAge = rows(CollectionFilter.Filter(status = CollectionFilter.Status.OWES))
        assertEquals("يوسف", byAge.first().name)
        assertEquals(90L, byAge.first().oldestDays)
        val byNewest = rows(CollectionFilter.Filter(sort = CollectionFilter.Sort.NEWEST))
        assertEquals("خالد", byNewest.first().name)
    }

    @Test
    fun currenciesNeverMixInOneRow() {
        val twoCurrencies = entries + entry("s3", "DEBT", "saleh", 20_000, "2026-11-20", currency = "SAR")
        val two = Snapshot(null, listOf("YER", "SAR"), parties, twoCurrencies)
        val saleh = two.collection(today, CollectionFilter.Filter(status = CollectionFilter.Status.OWES)).filter { it.name == "صالح" }
        assertEquals(2, saleh.size)
        assertEquals(setOf("YER", "SAR"), saleh.map { it.currency }.toSet())
        assertEquals(60_000, saleh.first { it.currency == "YER" }.openMinor)
        assertEquals(20_000, saleh.first { it.currency == "SAR" }.openMinor)
    }

    @Test
    fun defaultListIsTheSameWhoOwesListAsBefore() {
        // The old collection() signature is what the reminder logic and the rest of the screen still call.
        val before = snap.collection(today).map { it.partyId + "|" + it.currency }.toSet()
        val after = rows(CollectionFilter.Filter(status = CollectionFilter.Status.OWES)).map { it.partyId + "|" + it.currency }.toSet()
        assertEquals(before, after)
    }
}
