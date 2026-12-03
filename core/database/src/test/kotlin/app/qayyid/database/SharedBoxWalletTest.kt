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
    private var now = 1_000_000L
    private var idSeq = 0
    private val R = Side.RECEIVABLE
    private val box = "box-1"

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        dbA = QayyidDatabaseFactory.inMemoryForTests(ctx)
        dbB = QayyidDatabaseFactory.inMemoryForTests(ctx)
        a = LedgerRepository(dbA, clock = { now }, newId = { "a-${++idSeq}" })
        b = LedgerRepository(dbB, clock = { now }, newId = { "b-${++idSeq}" })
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
        val sa = x.walletState(cust, "YER"); val sb = y.walletState(cust, "YER")
        assertEquals("owed", sa.openDebts.sumOf { it.second }, sb.openDebts.sumOf { it.second })
        assertEquals("held", sa.total, sb.total)
        assertEquals("manual credit", sa.manualCredit, sb.manualCredit)
        assertEquals("balance", x.balance(cust, R, "YER"), y.balance(cust, R, "YER"))
    }

    @Test fun aWalletCollectTravelsAsAWalletPlacementAndBothPhonesAgree() {
        val (cust, _, big) = creditAndOpenDebt()
        assertEquals(6_000L, a.collectFromWallet(cust, "YER").ok()); tick()
        val o = toB(fileFromA())
        assertTrue("refused: ${o.refusal} ${o.readError}", o.ok)
        same(cust)
        assertEquals(1, dbB.ledgerDao().activeAllocationRowsOfDebt(big).count { it.origin == AllocationEntity.ORIGIN_WALLET })
        assertEquals(0L, b.walletState(cust, "YER").total)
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
        assertEquals(6_000L, a.collectFromWallet(cust, "YER").ok())
        val dayFile = a.exportBox(box, "dev-a", "هاتف أ", now, "2026-12-02", "2026-12-02", dayStart, now)
        assertTrue("the collect-only day must carry something", app.qayyid.domain.SharedBox.decode(dayFile, box).file!!.ops.isNotEmpty())
        assertTrue(toB(dayFile).ok)
        same(cust)
        assertEquals(0L, b.walletState(cust, "YER").total)
    }

    /** Voiding a placement is also a change with no entry: that day's file carries the void and the phones agree again. */
    @Test fun aVoidAloneMakesThatDaysFileToo() {
        val (cust, pay, _) = creditAndOpenDebt()
        a.collectFromWallet(cust, "YER").ok(); tick()
        assertTrue(toB(fileFromA()).ok)
        tick(); val dayStart = now; now += 86_400_000
        val wallet = dbA.ledgerDao().activeAllocationsOfPayment(pay).first { it.origin == AllocationEntity.ORIGIN_WALLET }
        a.voidAllocation(wallet.id).ok()
        val dayFile = a.exportBox(box, "dev-a", "هاتف أ", now, "2026-12-02", "2026-12-02", dayStart, now)
        assertTrue(toB(dayFile).ok)
        same(cust)
        assertEquals(6_000L, b.walletState(cust, "YER").total)
    }

    /** A phone restored from an older copy, or an old file forwarded late: the newer file arrived first. */
    @Test fun anOldFileArrivingAfterANewerOneDoesNotUndoTheCollect() {
        val (cust, pay, _) = creditAndOpenDebt()
        val old = fileFromA(); tick()
        a.collectFromWallet(cust, "YER").ok(); tick()
        val newer = fileFromA()
        assertTrue(toB(newer).ok)
        assertTrue("old file refused: ${toB(old).refusal}", toB(old).ok)
        same(cust)
        assertEquals(0L, b.walletState(cust, "YER").total)
        assertTrue(dbB.ledgerDao().activeAllocationsOfPayment(pay).isNotEmpty())
    }

    @Test fun aVoidedPlacementStaysVoidedWhenTheStaleFileComesAgain() {
        val (cust, pay, _) = creditAndOpenDebt()
        a.collectFromWallet(cust, "YER").ok(); tick()
        val stale = fileFromA(); tick()
        val wallet = dbA.ledgerDao().activeAllocationsOfPayment(pay).first { it.origin == AllocationEntity.ORIGIN_WALLET }
        a.voidAllocation(wallet.id).ok(); tick()
        assertTrue(toB(fileFromA()).ok)
        assertTrue(toB(stale).ok)
        same(cust)
    }

    /**
     * Both phones spend the SAME credit before they have seen each other: A covers a debt from the payment, B collects
     * the same credit onto another debt. Each file is then more than the payment holds. This records what each phone does
     * with the other's file today.
     */
    @Test fun twoPhonesSpendingTheSameCreditAreRefusedWholeNotHalfApplied() {
        val (cust, _, _) = creditAndOpenDebt()
        assertTrue(toB(fileFromA()).ok)            // both phones now hold the same book
        tick()
        // A: a new debt of 4,000 arrives and the merchant covers it from the 6,000 held.
        a.recordDebt(cust, R, "YER", Minor(4_000), "2026-12-03").ok(); tick()
        assertEquals(6_000L, a.collectFromWallet(cust, "YER").ok()); tick()
        // B, not yet knowing: collects the same credit onto the open 6,000 debt.
        assertEquals(6_000L, b.collectFromWallet(cust, "YER").ok()); tick()
        val bBefore = dbB.ledgerDao().allAllocations().size
        val toBRes = toB(fileFromA())
        val toARes = toA(fileFromB())
        println("A9/A2 result: toB ok=${toBRes.ok} refusal=${toBRes.refusal}; toA ok=${toARes.ok} refusal=${toARes.refusal}")
        // Whatever each phone answered, a refused file must leave its book exactly as it was.
        if (!toBRes.ok) assertEquals("refused file changed B", bBefore, dbB.ledgerDao().allAllocations().size)
        // and no phone may hold more placed than its payment: the money cannot be spent twice.
        for (db in listOf(dbA, dbB)) {
            val placed = db.ledgerDao().allAllocations().filter { it.voidedAt == null }.groupBy { it.paymentEntryId }
            for ((payId, rows) in placed) assertTrue("payment $payId over-placed",
                rows.sumOf { it.amountMinor } <= (db.ledgerDao().entry(payId)!!.amountMinor))
        }
    }
}
