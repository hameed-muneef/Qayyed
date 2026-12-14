package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.SharedBox
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * The second half of the two-phone matrix: the shapes [SharedBoxSyncTest] does not already play, each one on two books in
 * one process. What that process cannot fake is stated here rather than pretended:
 *
 * - Two processes, so two clocks that really disagree and a real share-sheet handoff are out of reach. Both books here get
 *   their own clock and their own id sequence, and every write advances its own clock, so a pass is newest-wins and never
 *   the device-id tie-break.
 * - One prefs file for the process, one cacheDir, and process-global rate objects. None of them is touched here: the
 *   repository takes the device id, the box id and the clock as parameters, and a file arrives as text, so no shared
 *   singleton is in the path. The controller layer above the repository is where those globals live, and it is not under
 *   test here.
 * - The filesystem, the encrypted database and the share handoff. [QayyidDatabaseFactory.inMemoryForTests] stands in for
 *   the database, and a file is a String passed straight from one book to the other.
 *
 * Two of these scenarios cannot be produced by an export today, because the export drags a row's dependencies in with it
 * (LedgerRepository.kt, the dependency pass in buildBoxFileFor). Each such file is therefore rebuilt from a real export with
 * only the rows the shape needs, which is what a file from another phone would look like to this book. The test says so
 * where it happens.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SharedBoxTwoPhoneTest {
    private lateinit var dbA: QayyidDatabase
    private lateinit var dbB: QayyidDatabase
    private lateinit var a: LedgerRepository
    private lateinit var b: LedgerRepository

    private val zone = ZoneId.of("Africa/Cairo")
    private var aNow = 0L
    private var bNow = 0L
    private var aSeq = 0
    private var bSeq = 0
    private val R = Side.RECEIVABLE
    private val box = "box-1"
    private val HOUR = 60L * 60 * 1000

    private fun dayStart(iso: String): Long =
        LocalDate.parse(iso).atStartOfDay(zone).toInstant().toEpochMilli()

    /** The window the controller exports for one day: first instant to the last, so two adjacent days never overlap. */
    private fun dayWindow(iso: String): Pair<Long, Long> {
        val d = LocalDate.parse(iso)
        return d.atStartOfDay(zone).toInstant().toEpochMilli() to
            d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
    }

    /** Both phones reach the morning of the given day. A is a second ahead of B, so no two writes share a timestamp. */
    private fun startDay(n: Int) {
        aNow = dayStart("2026-12-0$n") + 9 * HOUR
        bNow = aNow + 1000
    }

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        dbA = QayyidDatabaseFactory.inMemoryForTests(ctx)
        dbB = QayyidDatabaseFactory.inMemoryForTests(ctx)
        startDay(1)
        a = LedgerRepository(dbA, clock = { (aNow) }, newId = { "a-${++aSeq}" })
        b = LedgerRepository(dbB, clock = { (bNow) }, newId = { "b-${++bSeq}" })
        for (r in listOf(a, b)) {
            r.setupBusiness("Shop", "YE", listOf("YER"))
            r.ensureBox(box, "دفتر المحل")
        }
    }

    @After fun tearDown() {
        dbA.close()
        dbB.close()
    }

    /** The value, or the refusal the ledger gave: a ClassCastException here hides the reason the write was refused. */
    private fun <T> Result<T>.ok(): T = when (this) {
        is Result.Ok -> value
        is Result.Err -> throw AssertionError("refused with $error")
    }
    private fun daoA() = dbA.ledgerDao()
    private fun daoB() = dbB.ledgerDao()

    /** The file phone A sends for one day, the way the controller builds it: a real day window, not the whole book. */
    private fun exportDayA(iso: String, device: String = "dev-a"): String {
        val (from, to) = dayWindow(iso)
        return a.exportBox(box, device, "هاتف أ", aNow, iso, iso, from, to)
    }

    private fun importToB(text: String): LedgerRepository.ImportOutcome =
        b.importBox(text, box, "dev-b", "هاتف ب")

    private fun counts(o: LedgerRepository.ImportOutcome): LedgerRepository.ImportCounts {
        assertTrue("import refused: readError=${o.readError} refusal=${o.refusal} entry=${o.refusedEntryId}", o.ok)
        return o.counts!!
    }

    /** The rows a real file carries, in the order it carries them, with its own header kept. */
    private fun decode(text: String): SharedBox.File {
        val read = SharedBox.decode(text, box)
        assertTrue("read failed: ${read.error}", read.ok)
        return read.file!!
    }

    /**
     * The same file with only the rows named, rebuilt through the real encoder so the checksum matches. This is how a file
     * that carries one day's change and not the rows it depends on is produced: today's export always drags the dependency
     * in, so the shape has to be built, and the receiver's rule is what is under test.
     */
    private fun onlyRowsOf(text: String, ops: List<String>, allocations: List<String> = emptyList()): String {
        val f = decode(text)
        return SharedBox.encode(box, f.header.deviceId, f.header.deviceName, f.header.exportedAt,
            f.header.from, f.header.to,
            f.ops.filter { it.id in ops }, f.parties, f.allocations.filter { it.id in allocations })
    }

    /** A day of trading on phone A: a customer, a debt, and a payment with part of it placed on that debt. */
    private class Day(val party: String, val debt: String, val payment: String, val allocation: String)

    private fun tradeOnA(debt: Long = 10_000, paid: Long = 2_500, placed: Long = 2_500): Day {
        val cust = a.addParty("علي", "777123456", isCustomer = true, isSupplier = false).ok()
        aNow += 1000
        val d = a.recordDebt(cust, R, "YER", Minor(debt), "2026-12-01", due = "2026-12-15", description = "دين قديم").ok()
        aNow += 1000
        val p = a.recordPayment(cust, R, "YER", Minor(paid), "2026-12-01", allocs = mapOf(d.id to Minor(placed))).ok()
        aNow += 1000
        return Day(cust, d.id, p.id, daoA().activeAllocationsOfPayment(p.id).single().id)
    }

    /**
     * A phone that missed the day of an original entry then receives a later day carrying its reversal. The reversal cannot
     * land without the row it reverses, so it is held back, no stamp is written for it, and the book is unchanged. When the
     * missed day is sent and the same later file is sent again, both rows land.
     */
    @Test fun aReversalArrivingBeforeTheDayItReversesIsHeldBackAndLandsWhenThatDayIsSentFirst() {
        val day = tradeOnA()
        val day1 = exportDayA("2026-12-01")
        // B misses day 1 entirely.

        startDay(2)
        val reversal = a.reverse(day.payment, "2026-12-02").ok()
        val realDay2 = exportDayA("2026-12-02")
        // Today's export drags the payment in with the reversal, so this file would land whole on a phone that missed day 1.
        // The shape this scenario is about is a file carrying only the later day's own change, so it is rebuilt that way.
        assertTrue("the export carries the row the reversal needs", decode(realDay2).ops.any { it.id == day.payment })
        // The later day's own change is the cancellation and the void of the placement it sits on. The original it names is
        // what the export drags in and what this shape leaves out.
        val laterOnly = onlyRowsOf(realDay2, listOf(reversal.id), decode(realDay2).allocations.map { it.id })

        val first = importToB(laterOnly)
        assertNull("a reversal that cannot land is not a refusal of the file", first.refusal)
        val n = first.counts!!
        assertEquals("nothing lands", 0, n.entriesAdded)
        assertEquals("the reversal is held back and counted", 1, n.entriesSkippedDependent)
        assertEquals("its void is skipped with it, for the same reason", 1, n.placementsSkipped)
        assertNull("the row is not in this book", daoB().entry(reversal.id))
        assertNull("and it must not look applied", daoB().sharedOp(reversal.id))
        assertEquals(0, daoB().entryCount())

        // The day it reverses arrives, then the same later file is sent again: both land.
        assertEquals(2, counts(importToB(day1)).entriesAdded)
        val again = counts(importToB(laterOnly))
        assertEquals(1, again.entriesAdded)
        assertNotNull(daoB().entry(reversal.id))
        assertNotNull("the stamp lands with the row, not before it", daoB().sharedOp(reversal.id))
        assertEquals("the debt is open again on both phones", 10_000L, b.outstanding(day.debt).get())
        assertEquals(a.balance(day.party, R, "YER"), b.balance(day.party, R, "YER"))
    }

    /**
     * A placement arriving where the payment it draws on never landed on this phone. The placement is skipped rather than
     * rolled back through the ledger's trigger, the debt it would have touched is still right, and the payment's real day
     * lands the placement afterwards.
     */
    @Test fun aPlacementWhosePaymentNeverLandedIsSkippedAndTheDebtStillArrives() {
        val cust = a.addParty("سالم", null, isCustomer = true, isSupplier = false).ok()
        aNow += 1000
        val debt = a.recordDebt(cust, R, "YER", Minor(10_000), "2026-12-01").ok()
        aNow += 1000
        assertEquals(1, counts(importToB(exportDayA("2026-12-01"))).entriesAdded)

        startDay(2)
        val payment = a.recordPayment(cust, R, "YER", Minor(4_000), "2026-12-02").ok()
        aNow += 1000
        val alloc = a.allocate(payment.id, debt.id, Minor(2_500)).ok()
        aNow += 1000
        val realDay2 = exportDayA("2026-12-02")
        // The payment's own day never reached this phone, so the file is rebuilt without that row.
        val withoutPayment = onlyRowsOf(realDay2, decode(realDay2).ops.map { it.id }.filter { it != payment.id },
            decode(realDay2).allocations.map { it.id })

        val out = importToB(withoutPayment)
        assertNull("a placement with no payment here is skipped, not refused", out.refusal)
        val n = out.counts!!
        assertEquals(1, n.placementsSkipped)
        assertEquals(0, n.placementsAdded)
        assertNull("the placement does not land on a payment this book does not have", daoB().allocation(alloc))
        assertEquals("the debt it would have been placed on is untouched", 10_000L, b.outstanding(debt.id).get())
        assertEquals(1, daoB().entryCount())

        // The real day, with its payment, lands the placement.
        val real = counts(importToB(realDay2))
        assertEquals(1, real.entriesAdded)
        assertEquals(1, real.placementsAdded)
        assertEquals(7_500L, b.outstanding(debt.id).get())
    }

    /**
     * A placement arriving where the entry it draws on is already cancelled on this phone: the payment was reversed here,
     * which voided its own placements, and the other phone - never hearing of it - places more money from it.
     */
    @Test fun aPlacementOnAPaymentThisPhoneAlreadyCancelledIsSkipped() {
        val cust = a.addParty("عمر", null, isCustomer = true, isSupplier = false).ok()
        aNow += 1000
        val debt = a.recordDebt(cust, R, "YER", Minor(10_000), "2026-12-01").ok()
        aNow += 1000
        val payment = a.recordPayment(cust, R, "YER", Minor(4_000), "2026-12-01", allocs = mapOf(debt.id to Minor(2_000))).ok()
        aNow += 1000
        counts(importToB(exportDayA("2026-12-01")))

        // B cancels that payment here, which voids its own placement.
        startDay(2)
        b.reverse(payment.id, "2026-12-02").ok()
        assertTrue(daoB().liveAllocationsOn(payment.id).isEmpty())

        // A, unaware, places the rest of the payment on the same debt.
        a.allocate(payment.id, debt.id, Minor(1_500)).ok()
        aNow += 1000
        val lateAlloc = daoA().activeAllocationsOfPayment(payment.id).single { it.amountMinor == 1_500L }.id
        val day2 = exportDayA("2026-12-02")

        val out = importToB(day2)
        assertNull("a placement on a cancelled row must not refuse the file", out.refusal)
        val n = out.counts!!
        assertEquals(1, n.placementsSkipped)
        assertNull("no money lands on a payment this phone has cancelled", daoB().allocation(lateAlloc))
        assertEquals(0, n.entriesAdded)
        assertEquals("the debt, the payment and this phone's cancellation of it", 3, daoB().entryCount())
    }

    /**
     * The same text sent twice: no row twice, and no stamp rewritten. The counts alone cannot tell a replay that rewrote
     * every stamp from one that wrote nothing, so the stamps and their times are compared too.
     */
    @Test fun replayingTheSameFileWritesNoNewStampAndNoDuplicateRows() {
        tradeOnA()
        val file = exportDayA("2026-12-01")
        val first = counts(importToB(file))
        assertEquals(2, first.entriesAdded)
        assertEquals(1, first.placementsAdded)

        val entries = daoB().entryCount()
        val allocations = daoB().allocationCount()
        val stamps = daoB().allSharedOps().map { it.entryId to it.updatedAt }
        assertEquals("one stamp per row that landed", 2, stamps.size)

        val again = counts(importToB(file))
        assertEquals(0, again.entriesAdded)
        assertEquals(2, again.entriesAlreadyThere)
        assertEquals(1, again.placementsAlreadyThere)
        assertTrue(again.nothingApplied)
        assertEquals("no row twice", entries, daoB().entryCount())
        assertEquals("no placement twice", allocations, daoB().allocationCount())
        assertEquals("no stamp rewritten", stamps, daoB().allSharedOps().map { it.entryId to it.updatedAt })
        assertEquals(2, daoB().sharedOpCount())
    }

    /**
     * A cancellation whose target still carries a live placement here: the named refusal, nothing applied, and the way out
     * the refusal names - void the placement here, then send the same file again.
     */
    @Test fun theNamedRefusalRecoversWhenThePlacementIsVoidedHereAndTheSameFileIsSentAgain() {
        val cust = a.addParty("خالد", null, isCustomer = true, isSupplier = false).ok()
        aNow += 1000
        val debt = a.recordDebt(cust, R, "YER", Minor(4_000), "2026-12-01").ok()
        aNow += 1000
        val pay = a.recordPayment(cust, R, "YER", Minor(2_000), "2026-12-01").ok()
        aNow += 1000
        counts(importToB(exportDayA("2026-12-01")))
        // This phone places the payment on the debt. The other phone never sees that placement, so its own reverse passes.
        val placed = b.allocate(pay.id, debt.id, Minor(2_000)).ok()

        startDay(2)
        val reversal = a.reverse(debt.id, "2026-12-02").ok()
        val day2 = exportDayA("2026-12-02")

        val refused = importToB(day2)
        assertEquals("named, not generic", LedgerRepository.Refusal.REVERSAL_NEEDS_VOID, refused.refusal)
        assertEquals("the entry is named by its label", debt.reference, refused.refusedEntryRef)
        assertEquals("nothing was applied", 2, daoB().entryCount())
        assertNull(daoB().entry(reversal.id))
        assertNull("and the held-back row looks unapplied", daoB().sharedOp(reversal.id))

        // The way out the refusal names: void the placement here, then send the same file again.
        b.voidAllocation(placed).ok()
        assertTrue(daoB().liveAllocationsOn(debt.id).isEmpty())
        val out = counts(importToB(day2))
        assertEquals(1, out.entriesAdded)
        assertNotNull("the cancellation lands once nothing live sits on its target", daoB().entry(reversal.id))
        assertEquals(3, daoB().entryCount())
        assertEquals("both books agree on the account", a.balance(cust, R, "YER"), b.balance(cust, R, "YER"))
    }

    /**
     * A cancellation of a cancellation. A reversal cannot target a reversal, so this row cannot land anywhere: it is skipped
     * and counted with the rows left out, and the rest of the file - including the cancellation it names - lands.
     *
     * Recorded, not fixed: the screen reports a skipped row with S.boxImportExcluded, whose words say the movement the row
     * follows is "not in your book yet". For this shape that is wrong: the file carries the target, and the target is a
     * cancellation, which nothing may cancel.
     */
    @Test fun aCancellationOfAReversalIsSkippedAndNotARefusalOfTheFile() {
        val day = tradeOnA()
        counts(importToB(exportDayA("2026-12-01")))
        startDay(2)
        val reversal = a.reverse(day.payment, "2026-12-02").ok()
        val realDay2 = exportDayA("2026-12-02")

        // The app refuses to reverse a reversal, so the file is built: a second cancellation pointing at the first.
        val f = decode(realDay2)
        val first = f.ops.first { it.id == reversal.id }
        val second = SharedBox.Op("hand-r2", "REVERSAL", first.partyId, first.side, first.currency,
            first.amountMinor, -first.effectMinor, "2026-12-02", "R-000002", null, "إلغاء إلغاء",
            reversal.id, null, first.actor, first.purpose, aNow, aNow, "dev-a")
        val file = SharedBox.encode(box, "dev-a", "هاتف أ", aNow, "2026-12-02", "2026-12-02",
            f.ops + second, f.parties, f.allocations)

        val out = importToB(file)
        assertNull("a row that cannot land is not a refusal of the file", out.refusal)
        val n = out.counts!!
        assertEquals("skipped, and counted where the merchant can see it", 1, n.entriesSkippedDependent)
        assertNull("a cancellation of a cancellation is never written", daoB().entry("hand-r2"))
        assertNull(daoB().sharedOp("hand-r2"))
        // The rest of the file landed: the payment, the debt, and the cancellation of the payment.
        assertEquals(1, n.entriesAdded)
        assertNotNull(daoB().entry(reversal.id))
        assertEquals(3, daoB().entryCount())
        assertEquals(a.balance(day.party, R, "YER"), b.balance(day.party, R, "YER"))
    }
}
