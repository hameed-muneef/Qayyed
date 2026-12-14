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

/**
 * Two phones in one shared box, played through the merchant situations that matter: a day of trading landing whole on
 * the other phone, the same file arriving twice, a payment reversed the next day, a phone whose clock is a day ahead,
 * a file from another shop, a file edited on the way, and a file that tries to change money.
 *
 * The clock is set by hand, so "yesterday" and "today" are exact and the conflict rule is tested on real timestamps.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SharedBoxSyncTest {
    private lateinit var dbA: QayyidDatabase
    private lateinit var dbB: QayyidDatabase
    private lateinit var a: LedgerRepository
    private lateinit var b: LedgerRepository
    private var now = 1_000_000L
    private var idSeq = 0
    private val R = Side.RECEIVABLE
    private val box = "box-1"

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        dbA = QayyidDatabaseFactory.inMemoryForTests(ctx)
        dbB = QayyidDatabaseFactory.inMemoryForTests(ctx)
        a = LedgerRepository(dbA, clock = { TestClock.at(now) }, newId = { "id-${++idSeq}" })
        b = LedgerRepository(dbB, clock = { TestClock.at(now) }, newId = { "id-${++idSeq}" })
        for (r in listOf(a, b)) {
            r.setupBusiness("Shop", "YE", listOf("YER"))
            r.ensureBox(box, "دفتر المحل")
        }
        now += 1000
    }

    @After fun tearDown() {
        dbA.close()
        dbB.close()
    }

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun daoA() = dbA.ledgerDao()
    private fun daoB() = dbB.ledgerDao()

    /** The file phone A sends for the whole book, as the export action will build it. */
    private fun exportA(from: Long = 0L, to: Long = Long.MAX_VALUE, device: String = "dev-a"): String =
        a.exportBox(box, device, "هاتف أ", now, "2026-12-01", "2026-12-01", from, to)

    private fun importToB(text: String, device: String = "dev-b", at: Long = now): LedgerRepository.ImportOutcome =
        b.importBox(text, box, device, "هاتف ب", at)

    private fun counts(o: LedgerRepository.ImportOutcome): LedgerRepository.ImportCounts {
        assertTrue("import refused: readError=${o.readError} refusal=${o.refusal} entry=${o.refusedEntryId}", o.ok)
        return o.counts!!
    }

    /** A day of trading on phone A: a customer, a debt, and part of it paid. */
    private fun tradeOnA(): Triple<String, String, String> {
        val cust = a.addParty("علي", "777123456", isCustomer = true, isSupplier = false).ok()
        now += 1000
        val debt = a.recordDebt(cust, R, "YER", Minor(10_000), "2026-12-01", due = "2026-12-15", description = "دين قديم").ok()
        now += 1000
        val payment = a.recordPayment(cust, R, "YER", Minor(2_500), "2026-12-01", allocs = mapOf(debt.id to Minor(2_500))).ok()
        now += 1000
        return Triple(cust, debt.id, payment.id)
    }

    @Test fun aDayOfTradingLandsWholeOnTheOtherPhone() {
        val (cust, debt, _) = tradeOnA()
        val c = counts(importToB(exportA()))

        assertEquals(2, c.entriesAdded)
        assertEquals(1, c.partiesAdded)
        assertEquals(1, c.placementsAdded)
        assertEquals("علي", daoB().party(cust)?.name)
        assertEquals("777123456", daoB().party(cust)?.phone)
        assertEquals(2, daoB().entryCount())
        assertEquals(1, daoB().allocationCount())
        // the two phones agree on the account, on the debt, and on what is still open on it
        assertEquals(a.balance(cust, R, "YER"), b.balance(cust, R, "YER"))
        assertEquals(a.outstanding(debt).get(), b.outstanding(debt).get())
        assertEquals(7_500L, b.outstanding(debt).get())
    }

    @Test fun theSameFileArrivingTwiceAddsNothing() {
        tradeOnA()
        val file = exportA()
        counts(importToB(file))
        val again = counts(importToB(file))

        assertEquals(0, again.entriesAdded)
        assertEquals(2, again.entriesAlreadyThere)
        assertEquals(1, again.placementsAlreadyThere)
        assertEquals(2, daoB().entryCount())
        assertEquals(1, daoB().allocationCount())
        assertTrue(again.nothingApplied)
    }

    @Test fun aReversalTravelsWithTheRowItReversesAndWithTheVoidOnItsPlacement() {
        val (cust, debt, payment) = tradeOnA()
        counts(importToB(exportA()))
        assertEquals(7_500L, b.outstanding(debt).get())

        // the next day the merchant reverses that payment on phone A
        now += 86_400_000L
        val dayStart = now - 1000
        a.reverse(payment, "2026-12-02").ok()
        val file = exportA(from = dayStart, to = now)

        // the file carries the reversal, and the payment and the debt it needs to make sense of it
        val read = SharedBox.decode(file, box)
        assertTrue("read failed: ${read.error}", read.ok)
        assertEquals(3, read.file!!.ops.size)
        assertEquals(1, read.file!!.allocations.size)
        assertNotNull(read.file!!.allocations.single().voidedAt)

        val c = counts(importToB(file))
        assertEquals(1, c.entriesAdded)          // the reversal
        assertEquals(1, c.placementsVoided)      // its placement, voided before the reversal lands
        assertEquals(10_000L, b.outstanding(debt).get())  // the debt is open again, on both phones
        assertEquals(a.outstanding(debt).get(), b.outstanding(debt).get())
        assertEquals(a.balance(cust, R, "YER"), b.balance(cust, R, "YER"))
        assertEquals(0, daoB().activeAllocationsOfPayment(payment).size)
    }

    /**
     * Two phones cancel the same payment. A cancellation is a fact about the payment, not a row of its own, so the
     * second one is the same fact recorded twice: the file must apply and say the cancellation was already here,
     * instead of being refused whole by the unique index on reverses_entry_id (which must stay, or the money would be
     * taken off twice).
     */
    @Test fun aCancellationThisBookAlreadyHoldsDoesNotRefuseTheWholeFile() {
        val (cust, debt, payment) = tradeOnA()
        counts(importToB(exportA()))
        assertEquals(7_500L, b.outstanding(debt).get())

        // the next day both phones cancel that same payment, each with its own row id
        now += 86_400_000L
        val dayStart = now - 1000
        a.reverse(payment, "2026-12-02").ok()
        now += 1000
        b.reverse(payment, "2026-12-02").ok()
        now += 1000
        val file = exportA(from = dayStart, to = now)

        val c = counts(importToB(file))
        assertEquals(1, c.reversalsAlreadyThere) // the cancellation phone B recorded for itself
        assertEquals(0, c.entriesAdded)          // and nothing new was written for it
        assertEquals(10_000L, b.outstanding(debt).get())
        assertEquals(a.outstanding(debt).get(), b.outstanding(debt).get())
        assertEquals(a.balance(cust, R, "YER"), b.balance(cust, R, "YER"))
    }

    /**
     * The whole-file case: a debt written while a phone's clock ran a day ahead, then a normal payment placed on it, beside rows
     * that are fine. The debt is refused for its clock, so its placement has no row to attach to. The file must still land
     * for everything else and report the clock rejection, never the generic refusal (the alloc_rules trigger used to abort
     * the insert and roll back the whole file).
     */
    @Test fun aPlacementOnARowRefusedForItsClockIsSkippedAndTheRestOfTheFileLands() {
        val dbC = QayyidDatabaseFactory.inMemoryForTests(ApplicationProvider.getApplicationContext())
        var cNow = now
        val c = LedgerRepository(dbC, clock = { TestClock.at(cNow) }, newId = { "id-c-${++idSeq}" })
        try {
            c.setupBusiness("Shop", "YE", listOf("YER"))
            c.ensureBox(box, "دفتر المحل")
            cNow += 1000
            val cust = c.addParty("خالد", null, isCustomer = true, isSupplier = false).ok()
            cNow += 1000
            val normalDebt = c.recordDebt(cust, R, "YER", Minor(5_000), "2026-12-01").ok()
            cNow += 1000
            c.recordPayment(cust, R, "YER", Minor(1_000), "2026-12-01", allocs = mapOf(normalDebt.id to Minor(1_000))).ok()
            // the clock runs 30 hours ahead for one debt, then is corrected
            val real = cNow
            cNow = real + 30L * 60 * 60 * 1000
            val futureDebt = c.recordDebt(cust, R, "YER", Minor(4_000), "2026-12-01").ok()
            cNow = real + 5000
            c.recordPayment(cust, R, "YER", Minor(700), "2026-12-01", allocs = mapOf(futureDebt.id to Minor(700))).ok()
            val file = c.exportBox(box, "dev-c", "هاتف ج", cNow, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)

            val at = real + 10_000
            val out = importToB(file, at = at)
            assertNull("the clock problem must not read as a generic refusal", out.refusal)
            val n = counts(out)
            assertEquals("the future-dated debt is named under the clock rejection", 1, n.entriesRejectedFuture)
            assertEquals("the normal debt and both payments land", 3, n.entriesAdded)
            assertEquals("only the placement on the normal debt lands", 1, n.placementsAdded)
            assertEquals(3, daoB().entryCount())
            assertEquals(1, daoB().allocationCount())
            assertNull(daoB().entry(futureDebt.id))
            assertEquals("the normal debt shows its payment", 4_000L, b.outstanding(normalDebt.id).get())
        } finally {
            dbC.close()
        }
    }

    /** The other direction: the payment and its placement are written while the clock runs ahead, onto a debt that is fine. */
    @Test fun aFutureDatedPaymentWithItsPlacementLeavesTheNormalDebtOpenAndTheRestLands() {
        val dbC = QayyidDatabaseFactory.inMemoryForTests(ApplicationProvider.getApplicationContext())
        var cNow = now
        val c = LedgerRepository(dbC, clock = { TestClock.at(cNow) }, newId = { "id-c-${++idSeq}" })
        try {
            c.setupBusiness("Shop", "YE", listOf("YER"))
            c.ensureBox(box, "دفتر المحل")
            cNow += 1000
            val cust = c.addParty("خالد", null, isCustomer = true, isSupplier = false).ok()
            cNow += 1000
            val debt = c.recordDebt(cust, R, "YER", Minor(5_000), "2026-12-01").ok()
            cNow += 1000
            c.recordPayment(cust, R, "YER", Minor(1_000), "2026-12-01", allocs = mapOf(debt.id to Minor(1_000))).ok()
            val real = cNow
            cNow = real + 30L * 60 * 60 * 1000
            val futurePayment = c.recordPayment(cust, R, "YER", Minor(700), "2026-12-01", allocs = mapOf(debt.id to Minor(700))).ok()
            val file = c.exportBox(box, "dev-c", "هاتف ج", cNow, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)

            val out = importToB(file, at = real + 10_000)
            assertNull("the clock problem must not read as a generic refusal", out.refusal)
            val n = counts(out)
            assertEquals("the future-dated payment is named under the clock rejection", 1, n.entriesRejectedFuture)
            assertEquals("the debt and the normal payment land", 2, n.entriesAdded)
            assertEquals("only the placement of the normal payment lands", 1, n.placementsAdded)
            assertNull(daoB().entry(futurePayment.id))
            assertEquals(1, daoB().allocationCount())
            assertEquals("the normal debt is open for what only the normal payment covered", 4_000L, b.outstanding(debt.id).get())
        } finally {
            dbC.close()
        }
    }

    /** A customer added while a phone's clock ran ahead is refused; the entry written for that customer afterwards is skipped with it. */
    @Test fun anEntryOfACustomerRefusedForItsClockIsSkippedAndTheRestOfTheFileLands() {
        val dbC = QayyidDatabaseFactory.inMemoryForTests(ApplicationProvider.getApplicationContext())
        var cNow = now
        val c = LedgerRepository(dbC, clock = { TestClock.at(cNow) }, newId = { "id-c-${++idSeq}" })
        try {
            c.setupBusiness("Shop", "YE", listOf("YER"))
            c.ensureBox(box, "دفتر المحل")
            cNow += 1000
            val fine = c.addParty("سالم", null, isCustomer = true, isSupplier = false).ok()
            cNow += 1000
            c.recordDebt(fine, R, "YER", Minor(3_000), "2026-12-01").ok()
            val real = cNow
            cNow = real + 30L * 60 * 60 * 1000
            val ahead = c.addParty("خالد", null, isCustomer = true, isSupplier = false).ok()
            cNow = real + 5000
            val orphan = c.recordDebt(ahead, R, "YER", Minor(4_000), "2026-12-01").ok()
            val file = c.exportBox(box, "dev-c", "هاتف ج", cNow, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)

            val out = importToB(file, at = real + 10_000)
            assertNull("the clock problem must not read as a generic refusal", out.refusal)
            val n = counts(out)
            assertEquals("the customer is named under the clock rejection", 1, n.partiesRejectedFuture)
            assertEquals("the entry of that customer is not counted a second time", 0, n.entriesRejectedFuture)
            assertEquals("the other customer's debt lands", 1, n.entriesAdded)
            assertEquals(1, n.partiesAdded)
            assertNull(daoB().party(ahead))
            assertNull(daoB().entry(orphan.id))
            assertEquals(1, daoB().entryCount())
        } finally {
            dbC.close()
        }
    }

    /** A cancellation written after the clock was corrected, of a row that was written while it ran ahead. */
    @Test fun aReversalOfARowRefusedForItsClockIsSkippedAndTheRestOfTheFileLands() {
        val dbC = QayyidDatabaseFactory.inMemoryForTests(ApplicationProvider.getApplicationContext())
        var cNow = now
        val c = LedgerRepository(dbC, clock = { TestClock.at(cNow) }, newId = { "id-c-${++idSeq}" })
        try {
            c.setupBusiness("Shop", "YE", listOf("YER"))
            c.ensureBox(box, "دفتر المحل")
            cNow += 1000
            val cust = c.addParty("خالد", null, isCustomer = true, isSupplier = false).ok()
            cNow += 1000
            val fine = c.recordDebt(cust, R, "YER", Minor(3_000), "2026-12-01").ok()
            val real = cNow
            cNow = real + 30L * 60 * 60 * 1000
            val ahead = c.recordDebt(cust, R, "YER", Minor(4_000), "2026-12-01").ok()
            cNow = real + 5000
            val reversal = c.reverse(ahead.id, "2026-12-01").ok()
            val file = c.exportBox(box, "dev-c", "هاتف ج", cNow, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)

            val out = importToB(file, at = real + 10_000)
            assertNull("the clock problem must not read as a generic refusal", out.refusal)
            val n = counts(out)
            assertEquals("the refused original is named under the clock rejection", 1, n.entriesRejectedFuture)
            assertEquals("the reversal is not counted a second time, and the normal debt lands", 1, n.entriesAdded)
            assertNull(daoB().entry(ahead.id))
            assertNull(daoB().entry(reversal.id))
            assertEquals(3_000L, b.outstanding(fine.id).get())
        } finally {
            dbC.close()
        }
    }

    /** Two books that each traded on their own both minted D-000001: the label is not the row's identity, so neither file is lost. */
    @Test fun twoBooksThatEachMintedTheirOwnNumbersImportEachOthersFiles() {
        val mineParty = b.addParty("عمر", null, isCustomer = true, isSupplier = false).ok()
        val mine = b.recordDebt(mineParty, R, "YER", Minor(1_000), "2026-12-01").ok()
        assertEquals("D-000001", mine.reference)
        val dbC = QayyidDatabaseFactory.inMemoryForTests(ApplicationProvider.getApplicationContext())
        var cNow = now
        val c = LedgerRepository(dbC, clock = { TestClock.at(cNow) }, newId = { "id-c-${++idSeq}" })
        try {
            c.setupBusiness("Shop", "YE", listOf("YER"))
            c.ensureBox(box, "دفتر المحل")
            cNow += 1000
            val p = c.addParty("سالم", null, isCustomer = true, isSupplier = false).ok()
            cNow += 1000
            val theirs = c.recordDebt(p, R, "YER", Minor(2_000), "2026-12-01").ok()
            assertEquals("D-000001", theirs.reference)
            cNow += 1000
            val file = c.exportBox(box, "dev-c", "هاتف ج", cNow, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)

            val out = importToB(file, at = cNow + 10_000)
            assertNull("a label this book already holds must not refuse the file", out.refusal)
            val n = counts(out)
            assertEquals("the incoming debt lands", 1, n.entriesAdded)
            assertEquals("the local row keeps its own label", "D-000001", daoB().entry(mine.id)!!.reference)
            assertEquals("the incoming row lands under this book's next free number", "D-000002", daoB().entry(theirs.id)!!.reference)
            assertEquals(listOf("D-000001 ← D-000002"), out.renumbered)
            assertEquals(2, daoB().entryCount())
        } finally {
            dbC.close()
        }
    }

    /** A placement whose debt this phone has already cancelled is skipped with it, and the rest of the file lands. */
    @Test fun aPlacementOnADebtCancelledHereIsSkippedAndTheRestOfTheFileLands() {
        val dbC = QayyidDatabaseFactory.inMemoryForTests(ApplicationProvider.getApplicationContext())
        var cNow = now
        val c = LedgerRepository(dbC, clock = { TestClock.at(cNow) }, newId = { "id-c-${++idSeq}" })
        try {
            c.setupBusiness("Shop", "YE", listOf("YER"))
            c.ensureBox(box, "دفتر المحل")
            cNow += 1000
            val p = c.addParty("سالم", null, isCustomer = true, isSupplier = false).ok()
            cNow += 1000
            val debt = c.recordDebt(p, R, "YER", Minor(4_000), "2026-12-01").ok()
            cNow += 1000
            // The debt travels alone first, and this phone cancels it: the other phone has not heard about that yet.
            val day1 = c.exportBox(box, "dev-c", "هاتف ج", cNow, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)
            assertNull(importToB(day1, at = cNow + 10_000).refusal)
            b.reverse(debt.id, "2026-12-02").ok()

            cNow += 1000
            val pay = c.recordPayment(p, R, "YER", Minor(2_000), "2026-12-02").ok()
            cNow += 1000
            val alloc = c.allocate(pay.id, debt.id, Minor(2_000)).ok()
            cNow += 1000
            val day2 = c.exportBox(box, "dev-c", "هاتف ج", cNow, "2026-12-02", "2026-12-02", 0L, Long.MAX_VALUE)

            val out = importToB(day2, at = cNow + 10_000)
            assertNull("a placement on a cancelled row must not refuse the file", out.refusal)
            assertEquals("the payment still lands", 1, counts(out).entriesAdded)
            assertNotNull(daoB().entry(pay.id))
            assertNull("the placement does not land on a cancelled debt", daoB().allocation(alloc))
            assertEquals("the debt, this phone's cancellation of it, and the payment", 3, daoB().entryCount())
        } finally {
            dbC.close()
        }
    }

    /** A dependent left out gets no stamp, so the same file sent again once the parent qualifies applies it. */
    @Test fun aSkippedDependentIsAppliedWhenTheSameFileComesAgainAfterItsParentQualifies() {
        val dbC = QayyidDatabaseFactory.inMemoryForTests(ApplicationProvider.getApplicationContext())
        var cNow = now
        val c = LedgerRepository(dbC, clock = { TestClock.at(cNow) }, newId = { "id-c-${++idSeq}" })
        try {
            c.setupBusiness("Shop", "YE", listOf("YER"))
            c.ensureBox(box, "دفتر المحل")
            cNow += 1000
            val p = c.addParty("سالم", null, isCustomer = true, isSupplier = false).ok()
            val real = cNow
            cNow = real + 30L * 60 * 60 * 1000
            val ahead = c.recordDebt(p, R, "YER", Minor(4_000), "2026-12-01").ok()
            cNow = real + 5000
            val reversal = c.reverse(ahead.id, "2026-12-01").ok()
            cNow += 1000
            val file = c.exportBox(box, "dev-c", "هاتف ج", cNow, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)

            val first = importToB(file, at = real + 10_000)
            assertNull(first.refusal)
            assertEquals("the original is refused for its clock", 1, counts(first).entriesRejectedFuture)
            assertNull(daoB().entry(ahead.id))
            assertNull(daoB().entry(reversal.id))
            assertNull("a row that was left out must not look applied", daoB().sharedOp(reversal.id))

            // The clock is no longer ahead of this phone: the same file sent again now lands both rows.
            val second = importToB(file, at = real + 31L * 60 * 60 * 1000)
            assertNull(second.refusal)
            assertNotNull(daoB().entry(ahead.id))
            assertNotNull("the reversal lands once its original is here", daoB().entry(reversal.id))
        } finally {
            dbC.close()
        }
    }

    /** Building a file writes nothing; the stamps land only when they are applied, and building twice gives the same stamps. */
    @Test fun buildingAFileWritesNoStampAndApplyingThemWritesThem() {
        val cust = a.addParty("علي", "777123456", isCustomer = true, isSupplier = false).ok()
        now += 1000
        val debt = a.recordDebt(cust, R, "YER", Minor(10_000), "2026-12-01").ok()
        now += 1000
        assertEquals("nothing is stamped before the file is built", null, daoA().sharedOp(debt.id))
        val built = a.buildBoxFile(box, "dev-a", "هاتف أ", now, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)
        assertEquals("building writes no stamp", null, daoA().sharedOp(debt.id))
        assertEquals(1, built.stamps.size)
        // Counting the unsent days builds the same file again: the same rows earn the same stamps, and nothing is written.
        val again = a.buildBoxFile(box, "dev-a", "هاتف أ", now, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)
        assertEquals("a second build earns the same stamps", 1, again.stamps.size)
        assertEquals("and still writes nothing", null, daoA().sharedOp(debt.id))
        a.applyStamps(built.stamps)
        assertNotNull("the stamp lands when it is applied", daoA().sharedOp(debt.id))
        assertEquals("and nothing is left to stamp", 0, a.buildBoxFile(box, "dev-a", "هاتف أ", now, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE).stamps.size)
    }

    /**
     * A day whose rows already carry their stamps is built whole when the same window is built again, and the phone that
     * never received it takes it. This is the way back from a cancelled handoff and from a row the other phone left out,
     * so a stamp must never be read as "this day is closed".
     */
    @Test fun aDayThatWasHandedOffIsBuiltWholeWhenTheSameWindowIsBuiltAgain() {
        val cust = a.addParty("علي", "777123456", isCustomer = true, isSupplier = false).ok()
        now += 1000
        a.recordDebt(cust, R, "YER", Minor(10_000), "2026-12-01").ok()
        now += 1000
        val first = a.buildBoxFile(box, "dev-a", "هاتف أ", now, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)
        a.applyStamps(first.stamps)

        val again = a.buildBoxFile(box, "dev-a", "هاتف أ", now, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)
        assertEquals("the day goes out again, row and all", 1, SharedBox.decode(again.text, box).file!!.ops.size)
        assertEquals("and it earns no new stamp", 0, again.stamps.size)

        // Nothing ever arrived on the other phone: the re-sent day lands there whole.
        assertEquals(1, counts(importToB(again.text)).entriesAdded)
    }

    /** A cancellation of a row that still carries a live placement here is refused by name, not skipped and not generic. */
    @Test fun aCancellationOfARowWithALivePlacementHereIsNamedWithItsWayOut() {
        val dbC = QayyidDatabaseFactory.inMemoryForTests(ApplicationProvider.getApplicationContext())
        var cNow = now
        val c = LedgerRepository(dbC, clock = { TestClock.at(cNow) }, newId = { "id-c-${++idSeq}" })
        try {
            c.setupBusiness("Shop", "YE", listOf("YER"))
            c.ensureBox(box, "دفتر المحل")
            cNow += 1000
            val p = c.addParty("سالم", null, isCustomer = true, isSupplier = false).ok()
            cNow += 1000
            val debt = c.recordDebt(p, R, "YER", Minor(4_000), "2026-12-01").ok()
            cNow += 1000
            val pay = c.recordPayment(p, R, "YER", Minor(2_000), "2026-12-01").ok()
            cNow += 1000
            val day1 = c.exportBox(box, "dev-c", "هاتف ج", cNow, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)
            assertNull(importToB(day1, at = cNow + 10_000).refusal)
            // This phone places money on that debt. The other phone never sees the placement, so its own reverse passes.
            b.allocate(pay.id, debt.id, Minor(2_000)).ok()
            cNow += 1000
            val reversal = c.reverse(debt.id, "2026-12-02").ok()
            cNow += 1000
            val day2 = c.exportBox(box, "dev-c", "هاتف ج", cNow, "2026-12-01", "2026-12-02", 0L, Long.MAX_VALUE)

            val out = importToB(day2, at = cNow + 10_000)
            assertEquals("named, not generic", LedgerRepository.Refusal.REVERSAL_NEEDS_VOID, out.refusal)
            assertEquals("the entry is named by its label", debt.reference, out.refusedEntryRef)
            assertEquals("nothing was applied", 2, daoB().entryCount())
            assertNull(daoB().entry(reversal.id))
        } finally {
            dbC.close()
        }
    }

    /** A book whose counter sits behind a label it already holds must not mint that label when it relabels an incoming row. */
    @Test fun aRelabelledRowNeverTakesALabelThisBookAlreadyHolds() {
        val mineParty = b.addParty("عمر", null, isCustomer = true, isSupplier = false).ok()
        val mine = b.recordDebt(mineParty, R, "YER", Minor(1_000), "2026-12-01").ok()
        assertEquals("D-000001", mine.reference)
        // A label this book holds without its counter knowing: the shape of a book that imported before the counter was stepped.
        daoB().insertEntry(LedgerEntryEntity("hand-1", "D-000002", "DEBT", mineParty, "RECEIVABLE", "YER",
            500L, 500L, "2026-12-01", null, null, now, null, null, "test", LedgerEntryEntity.PURPOSE_NONE))
        assertEquals("the counter is still behind that label", 2L, daoB().counter("D"))
        val dbC = QayyidDatabaseFactory.inMemoryForTests(ApplicationProvider.getApplicationContext())
        var cNow = now
        val c = LedgerRepository(dbC, clock = { TestClock.at(cNow) }, newId = { "id-c-${++idSeq}" })
        try {
            c.setupBusiness("Shop", "YE", listOf("YER"))
            c.ensureBox(box, "دفتر المحل")
            cNow += 1000
            val p = c.addParty("سالم", null, isCustomer = true, isSupplier = false).ok()
            cNow += 1000
            val theirs = c.recordDebt(p, R, "YER", Minor(2_000), "2026-12-01").ok()
            cNow += 1000
            val file = c.exportBox(box, "dev-c", "هاتف ج", cNow, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)

            val out = importToB(file, at = cNow + 10_000)
            assertNull("a label this book already holds must not refuse the file", out.refusal)
            assertEquals(1, counts(out).entriesAdded)
            assertEquals("D-000003", daoB().entry(theirs.id)!!.reference)
            assertEquals(3, daoB().entryCount())
        } finally {
            dbC.close()
        }
    }

    /** A phone that imports first and records afterwards must not mint a number the file already holds. */
    @Test fun aBookThatImportedFirstStillRecordsWithAFreshNumber() {
        val dbC = QayyidDatabaseFactory.inMemoryForTests(ApplicationProvider.getApplicationContext())
        var cNow = now
        val c = LedgerRepository(dbC, clock = { TestClock.at(cNow) }, newId = { "id-c-${++idSeq}" })
        try {
            c.setupBusiness("Shop", "YE", listOf("YER"))
            c.ensureBox(box, "دفتر المحل")
            cNow += 1000
            val p = c.addParty("سالم", null, isCustomer = true, isSupplier = false).ok()
            cNow += 1000
            c.recordDebt(p, R, "YER", Minor(2_000), "2026-12-01").ok()
            cNow += 1000
            c.recordDebt(p, R, "YER", Minor(3_000), "2026-12-01").ok()
            cNow += 1000
            val file = c.exportBox(box, "dev-c", "هاتف ج", cNow, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)

            assertNull(importToB(file, at = cNow + 10_000).refusal)
            val mineParty = b.addParty("عمر", null, isCustomer = true, isSupplier = false).ok()
            val mine = b.recordDebt(mineParty, R, "YER", Minor(1_000), "2026-12-01")
            val made = (mine as? Result.Ok)?.value
            assertNotNull("recording after an import must not collide with a label the file brought", made)
            assertEquals("D-000003", made!!.reference)
            assertEquals(3, daoB().entryCount())
        } finally {
            dbC.close()
        }
    }

    /** The same file again, and then a real edit to it: a label this book changed on arrival is never read as a locked-field refusal. */
    @Test fun aRenumberedRowComesBackWithoutRefusingTheFile() {
        val mineParty = b.addParty("عمر", null, isCustomer = true, isSupplier = false).ok()
        b.recordDebt(mineParty, R, "YER", Minor(1_000), "2026-12-01").ok()
        val dbC = QayyidDatabaseFactory.inMemoryForTests(ApplicationProvider.getApplicationContext())
        var cNow = now
        val c = LedgerRepository(dbC, clock = { TestClock.at(cNow) }, newId = { "id-c-${++idSeq}" })
        try {
            c.setupBusiness("Shop", "YE", listOf("YER"))
            c.ensureBox(box, "دفتر المحل")
            cNow += 1000
            val p = c.addParty("سالم", null, isCustomer = true, isSupplier = false).ok()
            cNow += 1000
            val theirs = c.recordDebt(p, R, "YER", Minor(2_000), "2026-12-01").ok()
            cNow += 1000
            val first = c.exportBox(box, "dev-c", "هاتف ج", cNow, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)
            assertNull(importToB(first, at = cNow + 10_000).refusal)
            assertEquals("D-000002", daoB().entry(theirs.id)!!.reference)

            val again = importToB(first, at = cNow + 20_000)
            assertNull("the same file twice must not be refused", again.refusal)

            cNow += 5000
            c.editEntryDate(theirs.id, "2026-12-03").ok()
            val edited = c.exportBox(box, "dev-c", "هاتف ج", cNow, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)
            val out = importToB(edited, at = cNow + 10_000)
            assertNull("a label this book changed on arrival must not read as a locked field", out.refusal)
            assertEquals(1, counts(out).entriesUpdated)
            assertEquals("2026-12-03", daoB().entry(theirs.id)!!.entryDate)
            assertEquals("D-000002", daoB().entry(theirs.id)!!.reference)
        } finally {
            dbC.close()
        }
    }

    @Test fun aPhoneWhoseClockIsADayAheadIsNotAppliedSilently() {
        tradeOnA()
        // a third phone, its clock 30 hours ahead of this one, writes the day
        val dbC = QayyidDatabaseFactory.inMemoryForTests(ApplicationProvider.getApplicationContext())
        val c = LedgerRepository(dbC, clock = { TestClock.at(now + 30L * 60 * 60 * 1000) }, newId = { "id-c-${++idSeq}" })
        try {
            c.setupBusiness("Shop", "YE", listOf("YER"))
            c.ensureBox(box, "دفتر المحل")
            val cust = c.addParty("خالد", null, isCustomer = true, isSupplier = false).ok()
            c.recordDebt(cust, R, "YER", Minor(4_000), "2026-12-01").ok()
            val file = c.exportBox(box, "dev-c", "هاتف ج", now, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)

            val out = counts(importToB(file))
            assertEquals(1, out.entriesRejectedFuture)
            assertEquals(1, out.partiesRejectedFuture)
            assertEquals(0, out.entriesAdded)
            assertTrue("nothing should have landed", out.nothingApplied)
            assertEquals(0, daoB().entryCount())
            assertNull(daoB().party(cust))
        } finally {
            dbC.close()
        }
    }

    @Test fun aFileFromAnotherBoxIsRefusedWhole() {
        tradeOnA()
        val other = a.exportBox("box-2", "dev-a", "هاتف أ", now, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)
        val out = b.importBox(other, box, "dev-b", "هاتف ب", now)

        assertEquals(SharedBox.ReadError.FOREIGN_BOX, out.readError)
        assertNull(out.counts)
        assertEquals(0, daoB().entryCount())
    }

    @Test fun aFileEditedOnTheWayIsRefusedWhole() {
        tradeOnA()
        val text = exportA().replace("دين قديم", "دين جديد")
        val out = b.importBox(text, box, "dev-b", "هاتف ب", now)

        assertEquals(SharedBox.ReadError.CHECKSUM, out.readError)
        assertEquals(0, daoB().entryCount())
    }

    @Test fun aNewerDescriptionTravelsAndAnOlderFileDoesNotOverwriteIt() {
        val (_, debt, _) = tradeOnA()
        val firstFile = exportA()
        counts(importToB(firstFile))
        assertEquals("دين قديم", daoB().entry(debt)?.description)

        // the next day the merchant fixes the wording on phone A
        now += 86_400_000L
        a.editNote(debt, "دين قديم - بضاعة").ok()
        val c = counts(importToB(exportA(from = now - 1000, to = now)))
        assertEquals(1, c.entriesUpdated)
        assertEquals("دين قديم - بضاعة", daoB().entry(debt)?.description)

        // the old file arriving again (a phone resending yesterday) must not undo the fix
        val back = counts(importToB(firstFile))
        assertEquals(1, back.entriesKeptLocal)
        assertEquals("دين قديم - بضاعة", daoB().entry(debt)?.description)
    }

    @Test fun aFileThatTriesToChangeMoneyIsRefusedWholeAndNamesTheEntry() {
        val (_, debt, _) = tradeOnA()
        counts(importToB(exportA()))

        val read = SharedBox.decode(exportA(), box)!!
        val tampered = read.file!!.ops.map { o ->
            if (o.id != debt) o else SharedBox.Op(o.id, o.type, o.partyId, o.side, o.currency,
                o.amountMinor + 5_000, o.effectMinor + 5_000, o.entryDate, o.reference, o.dueDate, o.description,
                o.reversesEntryId, o.correctionOfId, o.actor, o.purpose, o.createdAt, o.updatedAt + 1_000, o.deviceId)
        }
        val file = SharedBox.encode(box, "dev-a", "هاتف أ", now, "2026-12-01", "2026-12-01",
            tampered, read.file!!.parties, read.file!!.allocations)

        val out = b.importBox(file, box, "dev-b", "هاتف ب", now)
        assertEquals(LedgerRepository.Refusal.LOCKED_ENTRY, out.refusal)
        assertEquals(debt, out.refusedEntryId)
        assertNull(out.counts)
        // the book is exactly as it was: the amount the merchant recorded still stands
        assertEquals(10_000L, daoB().entry(debt)?.amountMinor)
        assertEquals(2, daoB().entryCount())
    }

    @Test fun anImportLeavesOneLineInTheEditLog() {
        tradeOnA()
        counts(importToB(exportA()))

        val row = daoB().auditAll().single { it.action == "box.import" }
        assertEquals("box", row.entityType)
        assertEquals(box, row.entityId)
        assertTrue(row.afterJson!!.contains("entries_added"))
        assertTrue(row.afterJson!!.contains("\"device\":\"dev-a\""))
        assertNull(b.auditBroken())
    }

    @Test fun onlyWhatChangedInTheDayTravels() {
        val (cust, _, _) = tradeOnA()
        val plain = a.recordDebt(cust, R, "YER", Minor(3_000), "2026-12-01", description = "بضاعة").ok()
        now += 86_400_000L
        val dayStart = now - 1000
        a.editNote(plain.id, "بضاعة جديدة").ok()

        val read = SharedBox.decode(exportA(from = dayStart, to = now), box)
        assertTrue("read failed: ${read.error}", read.ok)
        // one row changed today, and it stands on its own, so nothing else comes along for the ride
        assertEquals(1, read.file!!.ops.size)
        assertEquals(plain.id, read.file!!.ops.single().id)
        assertEquals(0, read.file!!.allocations.size)
    }

    /**
     * The import line names each cancellation that was already here: the incoming row, the entry it cancels, the local
     * row, and both dates (here they differ, which is the case worth seeing in the log).
     */
    @Test fun theImportLineNamesEachCancellationThatWasAlreadyHere() {
        val (_, _, payment) = tradeOnA()
        counts(importToB(exportA()))
        now += 86_400_000L
        val dayStart = now - 1000
        val fromA = a.reverse(payment, "2026-12-02").ok()
        now += 1000
        val fromB = b.reverse(payment, "2026-12-03").ok()
        now += 1000
        counts(importToB(exportA(from = dayStart, to = now)))

        val line = daoB().auditAll().last { it.action == "box.import" }.afterJson!!
        assertTrue(line, line.contains("\"reversals_already_there\":\"1\""))
        assertTrue(line, line.contains("entry=" + fromA.id))
        assertTrue(line, line.contains("reverses=" + payment))
        assertTrue(line, line.contains("local=" + fromB.id))
        assertTrue(line, line.contains("local_date=2026-12-03"))
        assertTrue(line, line.contains("incoming_date=2026-12-02"))
    }

    /**
     * Two cancellations skipped in one file: each one is named with its own pair of dates and the count says two. And a
     * file that skipped nothing still carries the key, empty, like the other counters in the line.
     */
    @Test fun twoSkippedCancellationsAreEachNamedWithTheirOwnDates() {
        val (cust, _, payment) = tradeOnA()
        val debt2 = a.recordDebt(cust, R, "YER", Minor(3_000), "2026-12-01").ok()
        now += 1000
        counts(importToB(exportA()))
        val quiet = daoB().auditAll().last { it.action == "box.import" }.afterJson!!
        assertTrue(quiet, quiet.contains("\"reversals_already_there_detail\":\"\""))

        now += 86_400_000L
        val dayStart = now - 1000
        val aPay = a.reverse(payment, "2026-12-02").ok()
        val aDebt = a.reverse(debt2.id, "2026-12-04").ok()
        now += 1000
        val bPay = b.reverse(payment, "2026-12-03").ok()
        val bDebt = b.reverse(debt2.id, "2026-12-05").ok()
        now += 1000

        val c = counts(importToB(exportA(from = dayStart, to = now)))
        assertEquals(2, c.reversalsAlreadyThere)
        val line = daoB().auditAll().last { it.action == "box.import" }.afterJson!!
        assertTrue(line, line.contains("\"reversals_already_there\":\"2\""))
        assertTrue(line, line.contains("entry=" + aPay.id + " reverses=" + payment + " local=" + bPay.id +
            " local_date=2026-12-03 incoming_date=2026-12-02"))
        assertTrue(line, line.contains("entry=" + aDebt.id + " reverses=" + debt2.id + " local=" + bDebt.id +
            " local_date=2026-12-05 incoming_date=2026-12-04"))
    }
}
