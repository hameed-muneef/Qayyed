package app.qayyid.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.database.AllocationEntity
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.LedgerRepository
import app.qayyid.database.QayyidDatabase
import app.qayyid.database.QayyidDatabaseFactory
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
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/**
 * The allocation rule the owner approved, as tests.
 *
 * 1. A payment the merchant placed by hand (allocate / replaceAllocations) is manual: its rows are never re-spread,
 *    not on insert of another debt, not on a date edit, not on restore.
 * 2. A payment with no stored rows is automatic: it spreads FIFO against the debts as they stand now, so a debt added
 *    later with an earlier date, or a debt whose date is edited, takes its place in the order at read time.
 * 3. A partly manual payment keeps its manual rows exactly; only the unallocated remainder follows the FIFO order.
 * 4. Invariants that must hold after every write: the open total per account is debts minus payments, no debt shows
 *    more open than its own amount, no stored row points at another customer's debt, nothing negative, nothing over.
 *
 * These run on the JVM (Robolectric, in-memory Room), so they are the fast gate; the instrumented screens test :1276 is
 * the end-to-end acceptance for the same rule.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AllocationRuleTest {
    private lateinit var db: QayyidDatabase
    private lateinit var store: Store
    private lateinit var repo: LedgerRepository
    private val today = LocalDate.of(2026, 12, 1)
    private val cur = "YER"

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = QayyidDatabaseFactory.inMemoryForTests(ctx)
        store = Store(db, Mode.BUSINESS)
        repo = LedgerRepository(db)
        store.setup("Shop", "YE", listOf("YER", "SAR", "USD"))
    }

    @After fun tearDown() { db.close() }

    private fun day(back: Int) = today.minusDays(back.toLong()).toString()

    private fun customer(name: String): String = (store.addParty(name, null, true, false) as Result.Ok).value

    private fun debt(p: String, amount: Long, back: Int): String =
        (store.addDebt(p, Side.RECEIVABLE, cur, amount, null, day(back)) as Result.Ok).value.id

    private fun payment(p: String, amount: Long, back: Int): String =
        (store.addPayment(p, Side.RECEIVABLE, cur, amount, null, day(back)) as Result.Ok).value.id

    private fun snap() = store.snapshot()

    // openDebts pairs an entry DATE with the amount still open, not an id: the date is what aging needs.
    private fun oldestDays(s: Snapshot, p: String): Long? =
        s.openDebts(p, Side.RECEIVABLE, cur).firstOrNull()?.let { ChronoUnit.DAYS.between(LocalDate.parse(it.first), today) }

    private fun rows() = db.ledgerDao().allAllocations().map {
        listOf(it.id, it.paymentEntryId, it.debtEntryId, it.amountMinor.toString(), it.voidedAt?.toString())
    }.sortedBy { it[0] }

    // ---------------------------------------------------------------- 1. back-dated insert, end to end

    /**
     * The screens test :1276 in miniature: 8,000,000 owed from 6 days ago, 2,000,000 paid 3 days ago, then a 900,000
     * debt is added dated 120 days ago. The payment is automatic, so it follows the order now: 900,000 settles the
     * 120-day debt first and 1,100,000 goes to the 6-day one, leaving 6,900,000 open on it. Before the rule the stored
     * row froze 2,000,000 onto the 6-day debt and the 120-day debt stayed open, so the reminder named the customer.
     */
    @Test fun backDatedDebtTakesThePaymentFirst() {
        val c = customer("Salem")
        val six = debt(c, 8_000_000, 6)
        payment(c, 2_000_000, 3)
        val old = debt(c, 900_000, 120)

        val s = snap()
        val open = s.openDebts(c, Side.RECEIVABLE, cur)
        assertEquals(listOf(day(6) to 6_900_000L), open)
        assertEquals(6L, oldestDays(s, c))
        val coll = s.collection(today).single { it.partyId == c }
        assertEquals(6_900_000L, coll.openMinor)
        assertEquals(6L, coll.oldestDays)
        // the 120-day debt is fully settled, the 6-day one is not, and nothing is stored: the spread is read-time FIFO
        assertTrue(s.entry(old) != null)
        assertEquals(0L, db.ledgerDao().allocatedToDebt(old))
    }

    // ---------------------------------------------------------------- 2. date edit moves the same three displays

    /**
     * The date edit path (LedgerRepository.editEntryDate) rewrites nothing: the automatic payment is spread at read
     * time, so moving the debt's date back to 120 days moves the reminder, the aging bucket and the repayment badge
     * together, from one snapshot.
     */
    @Test fun dateEditMovesReminderAgingAndBadgeTogether() {
        val c = customer("Salem")
        val d = debt(c, 8_000_000, 6)
        payment(c, 2_000_000, 3)
        assertTrue(store.editEntryDate(d, day(120)) is Result.Ok)

        val s = snap()
        val open = s.openDebts(c, Side.RECEIVABLE, cur)
        assertEquals(1, open.size)
        assertEquals(day(120), open[0].first)
        assertEquals(6_000_000L, open[0].second)

        // reminder input: the customer's oldest open debt is now 120 days
        val coll = s.collection(today).single { it.partyId == c }
        assertEquals(120L, coll.oldestDays)
        // aging: everything in the over-90 bucket, nothing in the 0-30 bucket
        val aging = s.agingReport(Side.RECEIVABLE, cur, today).buckets.map { it.amountMinor }
        assertEquals(6_000_000L, aging[3])
        assertEquals(0L, aging[0] + aging[1] + aging[2])
        // repayment badge: the same oldest-open number
        assertEquals(120L, s.repayment(c, cur, today).oldestOpenDays)
    }

    // ---------------------------------------------------------------- 3. manual stays byte-identical

    @Test fun manualAllocationSurvivesADateEdit() {
        val c = customer("Salem")
        val a = debt(c, 500_000, 30)
        val b = debt(c, 500_000, 10)
        val p = payment(c, 500_000, 5)
        // the merchant puts the whole payment on the younger debt, by hand
        assertTrue(repo.replaceAllocations(p, mapOf(b to Minor(500_000))) is Result.Ok)
        val before = rows()

        // a date edit on a debt the manual row does not touch, and a debt inserted earlier than everything
        assertTrue(store.editEntryDate(a, day(200)) is Result.Ok)
        val c2 = debt(c, 100_000, 300)

        assertEquals(before, rows())
        val open = snap().openDebts(c, Side.RECEIVABLE, cur)
        // the manual row still covers the younger debt; the older two stay open because the payment is spent
        assertEquals(listOf(day(300) to 100_000L, day(200) to 500_000L), open)
    }

    // ---------------------------------------------------------------- 4. partly manual: rows stand, the leftover is credit

    @Test fun partlyManualKeepsItsRowsAndTheCreditCoversWhatHeOwes() {
        val c = customer("Salem")
        val a = debt(c, 500_000, 30)
        val b = debt(c, 500_000, 10)
        val p = payment(c, 1_000_000, 5)
        assertTrue(repo.replaceAllocations(p, mapOf(b to Minor(400_000))) is Result.Ok)
        val before = rows()

        // A debt older than everything arrives after the payment. The 400,000 the merchant placed by hand stays exactly
        // where he put it. The 600,000 he left unplaced is credit the merchant himself created, so saving a receivable
        // debt collects it onto what the customer owes, oldest first, up to what he owes and never more than he holds:
        // 300,000 settles the new 40-day debt and the other 300,000 goes on the 30-day one. That is a wallet placement,
        // not a manual row and not a payment, which is why the stored rows grow by two and the wallet empties.
        val c2 = debt(c, 300_000, 40)

        assertEquals("a live row must be the merchant's own or the wallet's", before.size + 2, rows().size)
        assertEquals("the merchant's own row moved", before, rows().filter { it[0] in before.map { r -> r[0] } })
        assertEquals(400_000L, db.ledgerDao().allocatedToDebt(b))
        assertEquals("the new debt was not covered by the credit he holds", 300_000L, db.ledgerDao().allocatedToDebt(c2))
        assertEquals("the rest of his credit did not cover the older debt", 300_000L, db.ledgerDao().allocatedToDebt(a))
        assertEquals("his wallet should be spent down to nothing, not left standing", emptyList<Pair<String, Long>>(), snap().walletTotals())
        assertEquals(listOf(day(30) to 200_000L, day(10) to 100_000L), snap().openDebts(c, Side.RECEIVABLE, cur))
    }

    // ---------------------------------------------------------------- 4b. withdrawing the last row returns it to automatic

    /**
     * Owner decision: voiding the last live manual row is the merchant withdrawing their own instruction, and the default
     * for every payment in this app is FIFO, so the payment becomes automatic again.
     */
    @Test fun voidingTheLastManualRowReturnsThePaymentToAutomatic() {
        val c = customer("Salem")
        val a = debt(c, 500_000, 30)
        val b = debt(c, 500_000, 10)
        val p = payment(c, 500_000, 5)
        assertTrue(repo.replaceAllocations(p, mapOf(b to Minor(500_000))) is Result.Ok)
        val row = db.ledgerDao().activeAllocationsOfPayment(p).single()
        assertTrue(repo.voidAllocation(row.id) is Result.Ok)

        // with no live rows the payment is automatic again: the 40-day debt that arrives later takes the money first
        val c2 = debt(c, 300_000, 40)
        val open = snap().openDebts(c, Side.RECEIVABLE, cur)
        assertEquals(listOf(day(30) to 300_000L, day(10) to 500_000L), open)
    }

    // ---------------------------------------------------------------- 4c. a restored old book ages like a fresh one

    /**
     * The owner's own path tonight: export a backup from the batch build, install this one, restore. That backup was
     * written before the origin column, so its stored rows are the old write-time spread. Restored as they are, his book
     * would freeze the spread exactly where the defect left it. It must age like the same numbers entered fresh.
     */
    @Test fun aRestoredOldBookAgesLikeAFreshOne() {
        val c = customer("Salem")
        val six = debt(c, 8_000_000, 6)
        val pay = payment(c, 2_000_000, 3)
        // the old writer's row: the whole payment on the younger debt
        db.ledgerDao().insertAllocation(app.qayyid.database.AllocationEntity("old-1", pay, six, 2_000_000, 3, null))
        debt(c, 900_000, 120)

        val out = java.io.ByteArrayOutputStream()
        app.qayyid.database.BackupService(db).export(
            out, "pw 123".toCharArray(), ByteArray(32) { (it * 3).toByte() }, "old-build",
            now = 5L, iterations = 1000, formatVersion = 2,
        mode = app.qayyid.backup.BackupMode.BUSINESS)
        // the staging factory, without triggers: two in-memory databases in one test share a name under Robolectric, and
        // the first one's triggers then collide on create. The restore installs triggers itself once the data verifies.
        val restored = QayyidDatabaseFactory.inMemoryStagingForTests(ApplicationProvider.getApplicationContext())
        try {
            app.qayyid.database.BackupService.restoreInto(restored, out.toByteArray(), app.qayyid.backup.Secret.Password("pw 123".toCharArray()), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
            assertEquals("the old rows must not survive the restore", 0, restored.ledgerDao().allocationCount())
            val r = Store(restored, Mode.BUSINESS).snapshot()
            // the same numbers entered fresh: 900,000 settles the 120-day debt first, the rest stays on the 6-day one
            assertEquals(listOf(day(6) to 6_900_000L), r.openDebts(c, Side.RECEIVABLE, cur))
            assertEquals(6L, oldestDays(r, c))
        } finally {
            restored.close()
        }
    }

    // ---------------------------------------------------------------- 5. invariants, seeded and randomised

    @Test fun invariantsHoldOverASeededBook() {
        val c1 = customer("Salem")
        val c2 = customer("Khaled")
        val s1 = (store.addParty("Supplier", null, false, true) as Result.Ok).value
        debt(c1, 8_000_000, 6); debt(c1, 900_000, 120); debt(c1, 250_000, 45)
        payment(c1, 2_000_000, 3); payment(c1, 1_000_000, 90)
        debt(c2, 700_000, 15); payment(c2, 900_000, 2) // overpayment: a credit, not a negative debt
        (store.addDebt(s1, Side.PAYABLE, cur, 4_000_000, null, day(20)) as Result.Ok)
        (store.addPayment(s1, Side.PAYABLE, cur, 1_500_000, null, day(4)) as Result.Ok)
        assertInvariants()
    }

    @Test fun invariantsHoldThroughRandomWrites() {
        val people = listOf(customer("A"), customer("B"), customer("C"))
        val rnd = Random(7)
        var manualWrites = 0
        repeat(60) { step ->
            val p = people[rnd.nextInt(people.size)]
            when (rnd.nextInt(8)) {
                0, 1 -> store.addDebt(p, Side.RECEIVABLE, cur, (1 + rnd.nextInt(5)) * 100_000L, null, day(rnd.nextInt(400)))
                2 -> store.addPayment(p, Side.RECEIVABLE, cur, (1 + rnd.nextInt(8)) * 100_000L, null, day(rnd.nextInt(400)))
                3 -> { // date edit on one of that customer's debts
                    val d = db.ledgerDao().activeEntries(p, Side.RECEIVABLE.name, cur, "DEBT").firstOrNull()
                    if (d != null) store.editEntryDate(d.id, day(rnd.nextInt(400)))
                }
                4, 5 -> { // a manual placement, sometimes partial, sometimes refused
                    val pay = db.ledgerDao().activeEntries(p, Side.RECEIVABLE.name, cur, "PAYMENT").firstOrNull()
                    val debts = db.ledgerDao().activeEntries(p, Side.RECEIVABLE.name, cur, "DEBT")
                    if (pay != null && debts.isNotEmpty()) {
                        val d = debts[rnd.nextInt(debts.size)]
                        val amount = minOf(pay.amountMinor, d.amountMinor) * (1 + rnd.nextInt(3)) / 3
                        if (amount > 0 && repo.replaceAllocations(pay.id, mapOf(d.id to Minor(amount))) is Result.Ok) manualWrites++
                    }
                }
                else -> { // a payment with no debt at all on the account yet
                    store.addPayment(p, Side.RECEIVABLE, cur, 100_000L, null, day(rnd.nextInt(400)))
                }
            }
            assertInvariants(step)
        }
        assertTrue("the random book must actually contain manual rows", manualWrites > 0)
    }

    /**
     * Every invariant in one place, checked after every write above and after every random step.
     */
    private fun assertInvariants(step: Int = -1) {
        val where = if (step >= 0) " (after step $step)" else ""
        val entries = db.ledgerDao().allEntries()
        val reversed = entries.mapNotNull { it.reversesEntryId }.toSet()
        fun live(e: LedgerEntryEntity) = e.type != "REVERSAL" && e.id !in reversed
        val byId = entries.associateBy { it.id }
        val s = snap()
        val liveRows = db.ledgerDao().allAllocations().filter { it.voidedAt == null }

        // Per account: open total is debts minus the manual rows minus the automatic pool actually spent. Nothing may be
        // negative or over-allocated, and conservation holds in the form that survives a payment bigger than the debts:
        // balance = open debts - credit, credit never below zero.
        val accounts = entries.filter { live(it) }.map { Triple(it.partyId, it.side, it.currency) }.distinct()
        for ((party, side, currency) in accounts) {
            val debts = entries.filter { live(it) && it.type == "DEBT" && it.partyId == party && it.side == side && it.currency == currency }
            val payments = entries.filter { live(it) && it.type == "PAYMENT" && it.partyId == party && it.side == side && it.currency == currency }
            val debtIds = debts.map { it.id }.toSet()
            val payIds = payments.map { it.id }.toSet()
            val rowsHere = liveRows.filter { it.debtEntryId in debtIds || it.paymentEntryId in payIds }
            val manualCover = rowsHere.sumOf { it.amountMinor }
            val pool = payments.filter { p -> liveRows.none { it.paymentEntryId == p.id } }.sumOf { it.amountMinor }
            val spent = minOf(pool, (debts.sumOf { it.amountMinor } - manualCover).coerceAtLeast(0L))
            val expected = debts.sumOf { it.amountMinor } - manualCover - spent
            val open = s.openDebts(party, app.qayyid.domain.Side.valueOf(side), currency)
            assertEquals("open total$where for $party/$side/$currency", expected, open.sumOf { it.second })
            for ((date, amount) in open) {
                assertTrue("open amount must be positive$where", amount > 0)
                LocalDate.parse(date) // the pair's first element is an ISO date, and aging depends on it parsing
                assertTrue("no open amount may exceed every debt's amount$where", amount <= debts.maxOfOrNull { it.amountMinor } ?: 0L)
            }
            val credit = payments.sumOf { it.amountMinor } - manualCover - spent
            assertTrue("credit must never be negative$where", credit >= 0L)
            assertEquals("balance must equal open minus credit$where",
                debts.sumOf { it.amountMinor } - payments.sumOf { it.amountMinor },
                open.sumOf { it.second } - credit)
        }

        // stored rows: same account as their payment, never over a payment or over a debt, and always the merchant's own
        for (r in liveRows) {
            val pay = byId[r.paymentEntryId] ?: error("row ${r.id} has no payment")
            val debt = byId[r.debtEntryId] ?: error("row ${r.id} has no debt")
            // A live row is the merchant's own placement or the wallet's: since collecting from the wallet is a placement
            // and never a payment, a customer's prepaid money covering what he owes is a row here too, and its origin says
            // where it came from. Nothing else about the row changes: same caps, same customer, same currency.
            assertTrue("a live row must be the merchant's own or the wallet's$where, was " + r.origin,
                r.origin == AllocationEntity.ORIGIN_MANUAL || r.origin == AllocationEntity.ORIGIN_WALLET)
            assertTrue("row amount must be positive$where", r.amountMinor > 0)
            assertEquals("row must stay on the payment's customer$where", pay.partyId, debt.partyId)
            assertEquals("row must stay on the payment's side$where", pay.side, debt.side)
            assertEquals("row must stay in the payment's currency$where", pay.currency, debt.currency)
            assertTrue("rows of a payment must not exceed it$where", liveRows.filter { it.paymentEntryId == pay.id }.sumOf { it.amountMinor } <= pay.amountMinor)
            assertTrue("rows on a debt must not exceed it$where", liveRows.filter { it.debtEntryId == debt.id }.sumOf { it.amountMinor } <= debt.amountMinor)
            assertTrue("a live row must not point at a reversed payment$where", live(pay))
            assertTrue("a live row must not point at a reversed debt$where", live(debt))
        }
    }
}
