package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The wallet across two phones and across a restore, in merchant terms.
 *
 * A wallet movement is a placement row, and placements travel in box files like any other. These cases ask what a
 * second phone ends up with when it receives a day that contains one, when it receives the days in two files, when an
 * old file arrives after a newer one (a restore, or a file forwarded late), and when both phones touch the same
 * customer's money on the same day. Each case states what it saw, including where the answer is a refusal.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SharedBoxWalletTest {
    private lateinit var dbA: QayyidDatabase
    private lateinit var dbB: QayyidDatabase
    private lateinit var a: LedgerRepository
    private lateinit var b: LedgerRepository
    private var now = TestClock.day("2026-12-10")
    private var idSeq = 0
    private val R = Side.RECEIVABLE
    private val box = "box-1"

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        dbA = QayyidDatabaseFactory.inMemoryForTests(ctx)
        dbB = QayyidDatabaseFactory.inMemoryForTests(ctx)
        a = LedgerRepository(dbA, clock = { (now) }, newId = { "a-${++idSeq}" })
        b = LedgerRepository(dbB, clock = { (now) }, newId = { "b-${++idSeq}" })
        for (r in listOf(a, b)) { r.setupBusiness("Shop", "YE", listOf("YER")); r.ensureBox(box, "دفتر المحل") }
        now += 1000
    }

    @After fun tearDown() { dbA.close(); dbB.close() }

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun tick() { now += 1000 }
    private fun fileFromA(from: Long = 0L) = a.exportBox(box, "dev-a", "هاتف أ", now, "2026-12-01", "2026-12-01", from, Long.MAX_VALUE)
    private fun fileFromB(from: Long = 0L) = b.exportBox(box, "dev-b", "هاتف ب", now, "2026-12-01", "2026-12-01", from, Long.MAX_VALUE)
    private fun toB(text: String) = b.importBox(text, box, "dev-b", "هاتف ب", now)
    private fun toA(text: String) = a.importBox(text, box, "dev-a", "هاتف أ", now)

    /** Ali paid 7,000 and 1,000 of it was placed by hand on the small debt: 6,000 sits as credit. A debt of 6,000 is open. */
    private fun creditAndOpenDebt(): Triple<String, String, String> {
        val cust = a.addParty("علي", null, isCustomer = true, isSupplier = false).ok(); tick()
        val small = a.recordDebt(cust, R, "YER", Minor(1_000), "2026-12-01").ok(); tick()
        val pay = a.recordPayment(cust, R, "YER", Minor(7_000), "2026-12-01").ok(); tick()
        a.allocate(pay.id, small.id, Minor(1_000)).ok(); tick()
        val big = a.recordDebt(cust, R, "YER", Minor(6_000), "2026-12-02").ok(); tick()
        return Triple(cust, pay.id, big.id)
    }

    private fun same(cust: String, x: LedgerRepository = a, y: LedgerRepository = b) {
        val sa = x.walletState(cust, Side.RECEIVABLE, "YER"); val sb = y.walletState(cust, Side.RECEIVABLE, "YER")
        assertEquals("owed", sa.openDebts.sumOf { it.second }, sb.openDebts.sumOf { it.second })
        assertEquals("held", sa.total, sb.total)
        assertEquals("manual credit", sa.manualCredit, sb.manualCredit)
        assertEquals("balance", x.balance(cust, R, "YER"), y.balance(cust, R, "YER"))
    }

    @Test fun aWalletCollectTravelsAsAWalletPlacementAndBothPhonesAgree() {
        val (cust, _, big) = creditAndOpenDebt()
        assertEquals(6_000L, a.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok()); tick()
        val o = toB(fileFromA())
        assertTrue("refused: ${o.refusal} ${o.readError}", o.ok)
        same(cust)
        assertEquals(1, dbB.ledgerDao().activeAllocationRowsOfDebt(big).count { it.origin == AllocationEntity.ORIGIN_WALLET })
        assertEquals(0L, b.walletState(cust, Side.RECEIVABLE, "YER").total)
    }

    /**
     * A day whose only change is a wallet collect still makes a file: the collect writes no entry, so the export carries the
     * payment and the debt it touched with the placement. The other phone then agrees (it was empty before this fix).
     */
    @Test fun aWalletCollectAloneMakesThatDaysFileAndBothPhonesAgree() {
        val (cust, _, _) = creditAndOpenDebt()
        assertTrue(toB(fileFromA()).ok)            // both phones hold the same book: 6,000 held, 6,000 open
        tick()
        val dayStart = now
        now += 86_400_000                          // the next day on phone A
        assertEquals(6_000L, a.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok())
        val dayFile = a.exportBox(box, "dev-a", "هاتف أ", now, "2026-12-02", "2026-12-02", dayStart, now)
        assertTrue("the collect-only day must carry something", app.qayyid.domain.SharedBox.decode(dayFile, box).file!!.ops.isNotEmpty())
        assertTrue(toB(dayFile).ok)
        same(cust)
        assertEquals(0L, b.walletState(cust, Side.RECEIVABLE, "YER").total)
    }

    /** Voiding a placement is also a change with no entry: that day's file carries the void and the phones agree again. */
    @Test fun aVoidAloneMakesThatDaysFileToo() {
        val (cust, pay, _) = creditAndOpenDebt()
        a.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok(); tick()
        assertTrue(toB(fileFromA()).ok)
        tick(); val dayStart = now; now += 86_400_000
        val wallet = dbA.ledgerDao().activeAllocationsOfPayment(pay).first { it.origin == AllocationEntity.ORIGIN_WALLET }
        a.voidAllocation(wallet.id).ok()
        val dayFile = a.exportBox(box, "dev-a", "هاتف أ", now, "2026-12-02", "2026-12-02", dayStart, now)
        assertTrue(toB(dayFile).ok)
        same(cust)
        assertEquals(6_000L, b.walletState(cust, Side.RECEIVABLE, "YER").total)
    }

    /** A phone restored from an older copy, or an old file forwarded late: the newer file arrived first. */
    @Test fun anOldFileArrivingAfterANewerOneDoesNotUndoTheCollect() {
        val (cust, pay, _) = creditAndOpenDebt()
        val old = fileFromA(); tick()
        a.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok(); tick()
        val newer = fileFromA()
        assertTrue(toB(newer).ok)
        assertTrue("old file refused: ${toB(old).refusal}", toB(old).ok)
        same(cust)
        assertEquals(0L, b.walletState(cust, Side.RECEIVABLE, "YER").total)
        assertTrue(dbB.ledgerDao().activeAllocationsOfPayment(pay).isNotEmpty())
    }

    @Test fun aVoidedPlacementStaysVoidedWhenTheStaleFileComesAgain() {
        val (cust, pay, _) = creditAndOpenDebt()
        a.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok(); tick()
        val stale = fileFromA(); tick()
        val wallet = dbA.ledgerDao().activeAllocationsOfPayment(pay).first { it.origin == AllocationEntity.ORIGIN_WALLET }
        a.voidAllocation(wallet.id).ok(); tick()
        assertTrue(toB(fileFromA()).ok)
        assertTrue(toB(stale).ok)
        same(cust)
    }

    private fun booksOf(db: QayyidDatabase) = db.ledgerDao().allAllocations().map { listOf(it.paymentEntryId, it.debtEntryId, it.amountMinor, it.voidedAt != null) }.sortedBy { it.toString() }

    /**
     * Both phones do the SAME thing before they have seen each other: each collects the 6,000 credit onto the same 6,000
     * debt. The two books end up logically identical (same payment, same debt, same amount) but the placement rows have
     * different ids, so each file carries a second 6,000 against a payment that holds 6,000: each is refused whole
     * (Refusal.PLACEMENT_CONFLICT). The merchant hears that the two placements clash and how to clear it, and the
     * phones stay stuck
     * although nothing is wrong. Recorded as found; de-duplicating by (payment, debt, amount) is a product decision,
     * because two merchants could really have meant two placements.
     */
    @Test fun twoPhonesMakingTheIdenticalPlacementAreBothRefusedAlthoughTheirBooksAgree() {
        val (cust, _, _) = creditAndOpenDebt()
        assertTrue(toB(fileFromA()).ok); tick()
        assertEquals(6_000L, a.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok()); tick()
        assertEquals(6_000L, b.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok()); tick()
        same(cust)                                   // the two books already agree on every figure
        val aBefore = booksOf(dbA); val bBefore = booksOf(dbB)
        val toBRes = toB(fileFromA()); val toARes = toA(fileFromB())
        assertTrue("B took A's file", !toBRes.ok); assertEquals(LedgerRepository.Refusal.PLACEMENT_CONFLICT, toBRes.refusal)
        assertTrue("A took B's file", !toARes.ok); assertEquals(LedgerRepository.Refusal.PLACEMENT_CONFLICT, toARes.refusal)
        assertEquals("a refused file leaves B's book as it was", bBefore, booksOf(dbB))
        assertEquals("a refused file leaves A's book as it was", aBefore, booksOf(dbA))
        same(cust)
    }

    /**
     * The real different-debts case. A adds an older debt of 4,000 and collects: the credit goes oldest first, 4,000 on the
     * new debt and 2,000 on the 6,000 one. B, not knowing, collects 6,000 onto the 6,000 debt. Each placement set is
     * legal alone and they cannot both stand, because together they spend 12,000 of a 6,000 credit. Each file is refused
     * whole; nothing is half-applied, and no payment is over-placed on either phone.
     */
    @Test fun twoPhonesSpendingTheSameCreditOnDifferentDebtsAreRefusedWholeNotHalfApplied() {
        val (cust, pay, big) = creditAndOpenDebt()
        assertTrue(toB(fileFromA()).ok); tick()
        val older = a.recordDebt(cust, R, "YER", Minor(4_000), "2026-12-01").ok(); tick()
        assertEquals(6_000L, a.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok()); tick()
        assertEquals(4_000L, dbA.ledgerDao().activeAllocationsOfPayment(pay).first { it.debtEntryId == older.id }.amountMinor)
        assertEquals(2_000L, dbA.ledgerDao().activeAllocationsOfPayment(pay).first { it.debtEntryId == big }.amountMinor)
        assertEquals(6_000L, b.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok()); tick()
        val aBefore = booksOf(dbA); val bBefore = booksOf(dbB)
        val toBRes = toB(fileFromA()); val toARes = toA(fileFromB())
        assertTrue("B took A's file", !toBRes.ok); assertEquals(LedgerRepository.Refusal.PLACEMENT_CONFLICT, toBRes.refusal)
        assertTrue("A took B's file", !toARes.ok); assertEquals(LedgerRepository.Refusal.PLACEMENT_CONFLICT, toARes.refusal)
        assertEquals("a refused file changed B", bBefore, booksOf(dbB))
        assertEquals("a refused file changed A", aBefore, booksOf(dbA))
        for (db in listOf(dbA, dbB)) {
            val placed = db.ledgerDao().allAllocations().filter { it.voidedAt == null }.groupBy { it.paymentEntryId }
            for ((payId, rows) in placed) assertTrue("payment $payId over-placed", rows.sumOf { it.amountMinor } <= db.ledgerDao().entry(payId)!!.amountMinor)
        }
    }

    /**
     * A file that voids a placement this phone still holds live must have that void counted in the clash check, or the
     * check would see money on the payment that the file has already taken off it.
     *
     * A voids his own 1,000 placement and spends the whole 7,000 payment: 6,000 on the big debt and 1,000 on the small
     * one. The payment holds exactly 7,000, so the file is legal. B still holds the old 1,000 live, so if the void were
     * ignored the check would read 1,000 + 7,000 against a 7,000 payment and refuse a good file. The import lands, and
     * B ends with the void and the 7,000 placed.
     */
    @Test fun aFileThatVoidsAPlacementThisPhoneHoldsLiveIsNotRefusedForTheMoneyItTookOff() {
        val (cust, pay, big) = creditAndOpenDebt()
        assertTrue(toB(fileFromA()).ok); tick()
        val mine = dbB.ledgerDao().activeAllocationsOfPayment(pay)
        assertEquals("B holds the 1,000 placement the file is about to void", 1, mine.size)
        val small = mine.single().debtEntryId

        val a1 = dbA.ledgerDao().activeAllocationsOfPayment(pay).single()
        a.voidAllocation(a1.id).ok(); tick()
        a.allocate(pay, big, Minor(6_000)).ok(); tick()
        a.allocate(pay, small, Minor(1_000)).ok(); tick()
        assertEquals(7_000L, dbA.ledgerDao().activeAllocationsOfPayment(pay).sumOf { it.amountMinor })
        assertEquals("A's own book voids the old row", 1, dbA.ledgerDao().allAllocations().count { it.voidedAt != null })

        val o = toB(fileFromA())
        assertTrue("a legal file was refused: ${o.refusal}", o.ok)
        val after = dbB.ledgerDao().allAllocations()
        assertEquals("the void landed on B", 1, after.count { it.voidedAt != null })
        assertEquals("B placed the whole payment", 7_000L, dbB.ledgerDao().activeAllocationsOfPayment(pay).sumOf { it.amountMinor })
        same(cust)
    }

    /**
     * The refusal's way out, followed exactly as the merchant is told: clear his own placements on that payment from the
     * distribution screen, then import the same file again. It goes through, and both phones agree.
     */
    @Test fun clearingThePlacementsOnThatPaymentLetsTheSameFileThroughAfterwards() {
        val (cust, pay, _) = creditAndOpenDebt()
        assertTrue(toB(fileFromA()).ok); tick()
        assertEquals(6_000L, a.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok()); tick()
        assertEquals(6_000L, b.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok()); tick()
        val stuck = fileFromA()
        assertEquals(LedgerRepository.Refusal.PLACEMENT_CONFLICT, toB(stuck).refusal)

        // The merchant's way out on B: clear his placements on that payment (the distribution screen saved empty).
        val mine = dbB.ledgerDao().activeAllocationsOfPayment(pay)
        assertTrue("B holds a placement to clear", mine.isNotEmpty())
        for (row in mine) assertTrue("voiding ${row.id} failed", b.voidAllocation(row.id) is Result.Ok)
        tick()
        assertTrue("B still holds a live placement on that payment", dbB.ledgerDao().activeAllocationsOfPayment(pay).isEmpty())

        // The same file, imported again, now lands: the clash is gone and nothing is half-applied.
        val again = toB(stuck)
        assertTrue("the file the merchant was told to retry still refused: ${again.refusal}", again.ok)
        assertEquals(6_000L, dbB.ledgerDao().activeAllocationsOfPayment(pay).sumOf { it.amountMinor })

        // His own book now says what his own clearing means: the file's placement covers the 6,000 debt, and the 1,000 he
        // had placed by hand is open again, because a row he voided stays voided when the same file comes back (a phone
        // that withdrew a placement keeps it withdrawn). So the file is unstuck, but the two books are not identical
        // until he places that 1,000 again: his own action, not the import's. Asserted, not assumed.
        assertEquals(1_000L, b.walletState(cust, Side.RECEIVABLE, "YER").openDebts.sumOf { it.second })
        assertEquals(0L, a.walletState(cust, Side.RECEIVABLE, "YER").openDebts.sumOf { it.second })
    }

    /**
     * A debt saved with collectWallet is covered from the customer's wallet inside the same transaction. Without the flag
     * (the way a box file writes a debt) nothing is placed. A customer with nothing in the wallet still gets his debt:
     * "nothing to place" is an answer, not a reason to undo the save.
     */
    @Test fun aDebtSavedWithTheFlagIsCoveredInTheSameTransaction() {
        val cust = a.addParty("علي", null, isCustomer = true, isSupplier = false).ok(); tick()
        val small = a.recordDebt(cust, R, "YER", Minor(1_000), "2026-12-01").ok(); tick()
        val pay = a.recordPayment(cust, R, "YER", Minor(7_000), "2026-12-01").ok(); tick()
        a.allocate(pay.id, small.id, Minor(1_000)).ok(); tick() // 6,000 stays as credit

        val plain = a.recordDebt(cust, R, "YER", Minor(2_000), "2026-12-02").ok(); tick()
        assertEquals(0, dbA.ledgerDao().activeAllocationRowsOfDebt(plain.id).size)

        val covered = a.recordDebt(cust, R, "YER", Minor(4_000), "2026-12-03", collectWallet = true).ok(); tick()
        val rows = dbA.ledgerDao().activeAllocationRowsOfDebt(covered.id)
        assertEquals(4_000L, rows.sumOf { it.amountMinor })
        assertTrue(rows.all { it.origin == AllocationEntity.ORIGIN_WALLET })
    }

    @Test fun aDebtForACustomerWithNothingInTheWalletIsStillSaved() {
        val cust = a.addParty("سالم", null, isCustomer = true, isSupplier = false).ok(); tick()
        val d = a.recordDebt(cust, R, "YER", Minor(500), "2026-12-01", collectWallet = true)
        assertTrue("the debt must survive a wallet with nothing in it", d is Result.Ok)
        assertEquals(500L, a.balance(cust, R, "YER"))
    }
}
