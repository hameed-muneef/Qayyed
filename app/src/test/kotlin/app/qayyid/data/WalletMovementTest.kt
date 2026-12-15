package app.qayyid.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.database.AllocationEntity
import app.qayyid.database.LedgerRepository
import app.qayyid.database.QayyidDatabase
import app.qayyid.database.QayyidDatabaseFactory
import app.qayyid.domain.LedgerError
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
 * The wallet as a movement: collecting from it, and a wallet covering a debt as it is written.
 *
 * The rule that keeps the book honest: spending wallet money is never a new payment. The deposit is already in the
 * ledger, so a payment here would leave the deposit standing and reduce the debt as well. A movement is a placement on
 * the payment that holds the credit, and these tests assert the totals cannot move twice.
 *
 * Most cases build their credit with manualCredit(), a payment the merchant placed by hand. That is the only credit that
 * can sit beside an open debt, but it is also why an early bug slipped through: collecting from the wallet counted an
 * AUTOMATIC payment's full amount as room although the read-time pool had already spent it. The cases at the end start
 * from automatic payments only, and a seeded random walk checks every collect against the wallet's own figures.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WalletMovementTest {
    private lateinit var db: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private var tick = TestClock.day("2026-06-02")
    private var idSeq = 0
    private lateinit var cust: String
    /** The save path the screens use: writing a debt there is what a merchant actually does. */
    private val store by lazy { Store(db, Mode.BUSINESS) }

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = QayyidDatabaseFactory.inMemoryForTests(ctx)
        repo = LedgerRepository(db, clock = { (++tick) }, newId = { "id-${++idSeq}" })
        repo.setupBusiness("Shop", "YE", listOf("YER", "SAR"))
        cust = (repo.addParty("Ali", null, isCustomer = true, isSupplier = false) as Result.Ok).value
    }

    @After fun tearDown() = db.close()

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun Result<*>.error(): LedgerError = (this as Result.Err).error
    private val R = Side.RECEIVABLE

    // The deposit names its side now that the wallet is side-aware; this fixture is the customer's, so it is R.
    private fun deposit(amount: Long, date: String = "2026-01-01") = repo.recordWalletDeposit(cust, R, "YER", Minor(amount), date).ok()
    private fun debt(amount: Long, date: String = "2026-01-05") = repo.recordDebt(cust, R, "YER", Minor(amount), date).ok()

    /**
     * A merchant's own placement that leaves credit behind. This is the only state in which a customer holds money and
     * still owes something: an automatic payment always spends itself on the open debts first, so credit can only sit
     * beside an open debt when the merchant placed money by hand.
     */
    private fun manualCredit(leftover: Long, placedOn: String, date: String = "2026-01-07") {
        val pay = repo.recordPayment(cust, R, "YER", Minor(leftover + 1_000), date).ok()
        repo.allocate(pay.id, placedOn, Minor(1_000)).ok()
    }

    /** Everything the customer owes, still open, by the same rule the screens read. */
    private fun open() = repo.walletState(cust, Side.RECEIVABLE, "YER").openDebts.sumOf { it.second }
    private fun held() = repo.walletState(cust, Side.RECEIVABLE, "YER").total

    @Test fun collectingFromAWalletSettlesTheDebtAndWritesNoPayment() {
        val small = debt(1_000, "2026-01-02")
        val big = debt(6_000, "2026-01-06")
        manualCredit(leftover = 6_000, placedOn = small.id)   // 7,000 paid, 1,000 placed: 6,000 credit sits still
        assertEquals(6_000L, held())
        assertEquals(6_000L, open())
        val netBefore = repo.balance(cust, R, "YER")
        assertEquals(6_000L, repo.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok())
        assertEquals(0L, open())
        assertEquals(0L, held())
        // No payment row was written: the money was already in the book, so the net balance cannot move twice.
        assertEquals(netBefore, repo.balance(cust, R, "YER"))
        assertEquals(1, db.ledgerDao().activeAllocationRowsOfDebt(big.id).count { it.origin == AllocationEntity.ORIGIN_WALLET })
        // The edit log answers the customer's question without a search: the row belongs to him, and it names the debt
        // his balance settled.
        val row = db.ledgerDao().auditRecent(10).first { it.action == "wallet.collect" }
        assertEquals(cust, row.entityId)
        assertTrue("the settled debt is named in the row: " + row.afterJson, row.afterJson.orEmpty().contains(big.id))
        assertTrue("the amount is named in the row", row.afterJson.orEmpty().contains("6000"))
    }

    @Test fun anEmptyWalletIsRefusedAndChangesNothing() {
        val d = debt(6_000)
        assertEquals(LedgerError.NothingInWallet, repo.collectFromWallet(cust, Side.RECEIVABLE, "YER").error())
        assertEquals(6_000L, open())
        assertEquals(0L, held())
        assertTrue(db.ledgerDao().activeAllocationRowsOfDebt(d.id).isEmpty())
    }

    @Test fun aShortWalletPlacesWhatItHasAndLeavesTheRestOwed() {
        val small = debt(1_000, "2026-01-02")
        debt(6_000, "2026-01-06")
        manualCredit(leftover = 2_500, placedOn = small.id)
        assertEquals(2_500L, repo.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok())
        assertEquals(3_500L, open())
        assertEquals(0L, held())
    }

    @Test fun theWalletNeverPlacesMoreThanTheCustomerHoldsOrOwes() {
        val small = debt(1_000, "2026-01-02")
        debt(4_000, "2026-01-06")
        manualCredit(leftover = 9_000, placedOn = small.id)
        // Asked for more than he owes: only the debt is settled and the rest stays in the wallet.
        assertEquals(4_000L, repo.collectFromWallet(cust, Side.RECEIVABLE, "YER", Minor(9_000)).ok())
        assertEquals(0L, open())
        assertEquals(5_000L, held())
    }

    @Test fun theDoubleCountGuardHoldsAcrossACollection() {
        val small = debt(1_000, "2026-01-02")
        debt(6_000, "2026-01-06")
        manualCredit(leftover = 6_000, placedOn = small.id)
        // The identity every screen leans on: what he owes plus what the shop holds is the same money before and after,
        // and the receivable total moves by exactly what the wallet settled and by nothing else.
        val openBefore = open(); val netBefore = repo.balance(cust, R, "YER")
        // The identity the screens lean on: receivable = open debts - credit, so open - held is the net and it cannot
        // move. (open + held is not conserved: collecting spends the credit against the debt.)
        val gapBefore = open() - held()
        val placed = repo.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok()
        assertEquals(gapBefore, open() - held())
        assertEquals(openBefore - placed, open())
        assertEquals(netBefore, repo.balance(cust, R, "YER"))
    }

    @Test fun aNewDebtIsCoveredByCreditTheMerchantPlacedByHand() {
        // Credit that would not spread on its own: a manual placement leaves a leftover, and the wallet must still
        // cover the next debt instead of showing it fully owed.
        val first = debt(1_000, "2026-01-02")
        val pay = repo.recordPayment(cust, R, "YER", Minor(3_000), "2026-01-03").ok()
        repo.allocate(pay.id, first.id, Minor(1_000)).ok()          // manual: 1,000 placed, 2,000 credit that stays put
        assertEquals(2_000L, held())
        val second = (store.addDebt(cust, R, "YER", 5_000, null, "2026-01-06") as Result.Ok).value
        assertEquals(1, db.ledgerDao().activeAllocationRowsOfDebt(second.id).count { it.origin == AllocationEntity.ORIGIN_WALLET })
        assertEquals(3_000L, open())   // 5,000 debt, 2,000 from the wallet
        assertEquals(0L, held())
        assertEquals(2_000L, store.walletPlacedOn(second.id))
    }

    @Test fun automaticCreditIsNeverTurnedIntoPlacements() {
        // A deposit with no placements spreads over the debts at read time. Writing rows for it would freeze the
        // spread, which is how a younger debt got paid while an older one stayed open.
        deposit(10_000, "2026-01-01")
        val d = (store.addDebt(cust, R, "YER", 6_000, null, "2026-01-05") as Result.Ok).value
        assertTrue(db.ledgerDao().activeAllocationRowsOfDebt(d.id).isEmpty())
        assertEquals(0L, open())
        assertEquals(4_000L, held())
    }

    @Test fun aWalletInAnotherCurrencyIsNotTouched() {
        deposit(10_000)
        val sar = (store.addDebt(cust, R, "SAR", 6_000, null, "2026-01-05") as Result.Ok).value
        assertTrue(db.ledgerDao().activeAllocationRowsOfDebt(sar.id).isEmpty())
        assertEquals(10_000L, held())
    }

    @Test fun aSuppliersDebtIsNeverCoveredByACustomersWallet() {
        val sup = (repo.addParty("Supplier", null, isCustomer = false, isSupplier = true) as Result.Ok).value
        deposit(10_000)
        val p = (store.addDebt(sup, Side.PAYABLE, "YER", 6_000, null, "2026-01-05") as Result.Ok).value
        assertTrue(db.ledgerDao().activeAllocationRowsOfDebt(p.id).isEmpty())
        assertEquals(10_000L, held())
    }

    /**
     * A statement the merchant already printed must not change because of something done after its period. The wallet
     * on 31 January counts a placement only if it existed then and had not been voided yet, so voiding it on 10 February
     * moves today's wallet and leaves the January figure exactly where it was.
     *
     * The same rule covers cancellations: the wallet and the "cancelled" mark on a period statement only count a
     * cancellation dated on or before the period's last day (see StatementPeriodCancellationTest).
     */
    @Test fun voidingAPlacementAfterThePeriodDoesNotChangeThePeriodsWallet() {
        fun at(date: String) = java.time.LocalDate.parse(date).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        tick = at("2026-01-07")
        val small = debt(1_000, "2026-01-02")
        manualCredit(leftover = 6_000, placedOn = small.id)
        val snapBefore = Store(db, Mode.BUSINESS).snapshot()
        assertEquals(6_000L, snapBefore.wallet(cust, Side.RECEIVABLE, "YER", "2026-01-31").total)

        tick = at("2026-02-10")
        repo.voidAllocation(db.ledgerDao().allAllocations().single().id).ok()

        val after = Store(db, Mode.BUSINESS).snapshot()
        assertEquals("the January statement changed after the fact", 6_000L, after.wallet(cust, Side.RECEIVABLE, "YER", "2026-01-31").total)
        // After the void the payment has no live rows, so today it is automatic pool money; in January it was still
        // a manual placement. The total is the same either way, so the kind of credit is what proves the date rule.
        assertEquals(0L, after.wallet(cust, Side.RECEIVABLE, "YER").manualCredit)
        assertEquals("January still sees the manual placement", 6_000L, after.wallet(cust, Side.RECEIVABLE, "YER", "2026-01-31").manualCredit)
    }

    @Test fun anAutomaticPaymentThatIsAlreadySpentIsNotWalletMoney() {
        // He paid 1,000 with no placements, then owes 1,300. The pool already covers 1,000 of it: open 300, held 0.
        debt(1_300, "2026-01-05")
        repo.recordPayment(cust, R, "YER", Minor(1_000), "2026-01-07").ok()
        assertEquals(300L, open())
        assertEquals(0L, held())
        assertEquals(LedgerError.NothingInWallet, repo.collectFromWallet(cust, Side.RECEIVABLE, "YER").error())
        assertEquals("nothing may be written", 0, db.ledgerDao().allAllocations().size)
        assertEquals(300L, open())
        assertEquals(0L, held())
    }

    @Test fun collectingTakesTheManualCreditAndLeavesAnExhaustedAutomaticPaymentAlone() {
        // P (automatic, 1,000) is exhausted on debt A. Q is a manual payment of 1,040 with 1,000 placed: 40 of credit.
        // Debt B (30) is open. The 30 must come from Q, and P must stay automatic so A stays covered.
        val a = debt(1_000, "2026-01-02")
        val p = repo.recordPayment(cust, R, "YER", Minor(1_000), "2026-01-03").ok()
        val keep = debt(1_000, "2026-01-04")
        val q = repo.recordPayment(cust, R, "YER", Minor(1_040), "2026-01-05").ok()
        repo.allocate(q.id, keep.id, Minor(1_000)).ok()
        debt(30, "2026-01-06")
        assertEquals(40L, repo.walletState(cust, Side.RECEIVABLE, "YER").manualCredit)
        assertEquals(30L, open())
        assertEquals(30L, repo.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok())
        assertEquals(0L, open())
        assertEquals(10L, held())
        assertTrue("the automatic payment was frozen into a manual one", db.ledgerDao().activeAllocationsOfPayment(p.id).isEmpty())
        assertEquals(0L, db.ledgerDao().activeAllocationRowsOfDebt(a.id).size.toLong())
    }

    /**
     * A second model of the wallet, written as plain arithmetic from the rule in the domain's header and sharing no code
     * with it: payments with no live placement form a pool that is spent on open debts oldest first; a payment with live
     * placements keeps its leftover as manual credit. The random walk below drives the repository and this model with the
     * same operations and compares them after every step.
     */
    private class Model {
        class D(val id: String, val amt: Long, var date: String) { var rev = false }
        class P(val id: String, val amt: Long, var date: String) { var rev = false; val placed = LinkedHashMap<String, Long>() }
        val ds = ArrayList<D>(); val ps = ArrayList<P>()
        fun placedOn(d: D) = ps.filter { !it.rev }.sumOf { it.placed[d.id] ?: 0L }
        fun room(p: P) = p.amt - p.placed.values.sum()
        /** Open debts after the pool, oldest first, and what the pool has left over. */
        fun open(): Pair<List<Pair<D, Long>>, Long> {
            var pool = ps.filter { !it.rev && it.placed.isEmpty() }.sumOf { it.amt }
            val out = ArrayList<Pair<D, Long>>()
            for (d in ds.filter { !it.rev }.sortedWith(compareBy({ it.date }, { it.id }))) {
                val left = maxOf(0L, d.amt - placedOn(d))
                val take = minOf(pool, left); pool -= take
                if (left - take > 0) out += d to (left - take)
            }
            return out to pool
        }
        fun owed() = open().first.sumOf { it.second }
        /** The ordered open-debt list as (entry date, open amount), oldest first, ties by id, written here and not read from the code. The wallet state reports the date, not the id, so same-date debts are compared by date and amount only. */
        fun openList() = open().first.map { it.first.date to it.second }
        fun manual() = ps.filter { !it.rev && it.placed.isNotEmpty() }.sumOf { room(it) }
        fun held() = open().second + manual()
        fun net() = ds.filter { !it.rev }.sumOf { it.amt } - ps.filter { !it.rev }.sumOf { it.amt }
        /** What a collect should move, and the placements it should write. */
        fun collect(amount: Long?): Long {
            val credit = ps.filter { !it.rev && it.placed.isNotEmpty() }.sumOf { room(it) }
            val opens = open().first
            val want = minOf(amount ?: Long.MAX_VALUE, credit, opens.sumOf { it.second })
            if (want <= 0L) return 0L
            var left = want
            for ((d, o) in opens) {
                var dl = o
                while (dl > 0 && left > 0) {
                    val p = ps.filter { !it.rev && it.placed.isNotEmpty() && room(it) > 0 }.minWithOrNull(compareBy({ it.date }, { it.id })) ?: return want - left
                    val take = minOf(dl, room(p), left)
                    p.placed[d.id] = (p.placed[d.id] ?: 0L) + take
                    dl -= take; left -= take
                }
            }
            return want
        }
    }

    /**
     * Debts, payments, hand placements, collects (whole and partial), voids of a placement, cancellations, date edits, in
     * two currencies at once, in a seeded random order. After every step the repository's wallet, owed and net balance
     * must equal the plain-arithmetic [Model]'s, including the ORDERED list of open debts (date and amount), so a collect that
     * settles the wrong debt fails even when the sums agree. The placement order is written in the Model on its own: oldest
     * debt first by date, same-date entries by id (the rule the code states), and oldest payment first the same way.
     * NOT covered by this walk: archive, restore from a backup, the shared box, and period statements.
     */
    @Test fun aRandomWalkNeverLetsTheWalletDisagreeWithAPlainArithmeticModel() {
        val rnd = java.util.Random(20261203L); val kr = kotlin.random.Random(20261203)
        var dateSeq = 0
        fun nextDate() = "2026-03-%02d".format(1 + (dateSeq++ % 28))
        var editSeq = 0
        repeat(40) { round ->
            val c = (repo.addParty("P$round", null, isCustomer = true, isSupplier = false) as Result.Ok).value
            val models = mapOf("YER" to Model(), "SAR" to Model())
            dateSeq = 0
            repeat(24) { step ->
                val cur = if (rnd.nextBoolean()) "YER" else "SAR"
                val m = models.getValue(cur)
                val tag = "round $round step $step $cur"
                when (rnd.nextInt(9)) {
                    0 -> if (dateSeq < 28) { val d = nextDate(); val a = 100L * (1 + rnd.nextInt(20))
                        m.ds += Model.D(repo.recordDebt(c, R, cur, Minor(a), d).ok().id, a, d) }
                    1 -> if (dateSeq < 28) { val d = nextDate(); val a = 100L * (1 + rnd.nextInt(20))
                        m.ps += Model.P(repo.recordPayment(c, R, cur, Minor(a), d).ok().id, a, d) }
                    2 -> { val p = m.ps.filter { !it.rev }.randomOrNull(kr); val d = m.ds.filter { !it.rev }.randomOrNull(kr)
                        if (p != null && d != null) {
                            val a = 100L * (1 + rnd.nextInt(5))
                            val fits = a <= m.room(p) && a <= d.amt - m.placedOn(d)
                            val r = repo.allocate(p.id, d.id, Minor(a))
                            assertEquals("$tag allocate accepted", fits, r is Result.Ok)
                            if (fits) p.placed[d.id] = (p.placed[d.id] ?: 0L) + a
                        } }
                    3 -> assertEquals("$tag collect all", m.collect(null).let { if (it == 0L) null else it },
                        repo.collectFromWallet(c, Side.RECEIVABLE, cur).let { if (it is Result.Ok) it.value else null })
                    4 -> { val a = 100L * (1 + rnd.nextInt(8))
                        assertEquals("$tag collect $a", m.collect(a).let { if (it == 0L) null else it },
                            repo.collectFromWallet(c, Side.RECEIVABLE, cur, Minor(a)).let { if (it is Result.Ok) it.value else null }) }
                    5 -> { val p = m.ps.filter { !it.rev && it.placed.isNotEmpty() }.randomOrNull(kr)
                        if (p != null) {
                            val row = db.ledgerDao().activeAllocationsOfPayment(p.id).random(kr)
                            repo.voidAllocation(row.id).ok()
                            val left = (p.placed[row.debtEntryId] ?: 0L) - row.amountMinor
                            if (left > 0) p.placed[row.debtEntryId] = left else p.placed.remove(row.debtEntryId)
                        } }
                    6 -> { val d = m.ds.filter { !it.rev }.randomOrNull(kr)
                        if (d != null) {
                            val r = repo.reverse(d.id, "2026-06-01")
                            if (m.placedOn(d) > 0) assertEquals("$tag debt with placements is refused", LedgerError.DebtHasActiveAllocations, r.error())
                            else { r.ok(); d.rev = true }
                        } }
                    7 -> { val p = m.ps.filter { !it.rev }.randomOrNull(kr)
                        if (p != null) { repo.reverse(p.id, "2026-06-01").ok(); p.rev = true; p.placed.clear() } }
                    else -> { val e = (m.ds.filter { !it.rev } + m.ps.filter { !it.rev }).randomOrNull(kr)
                        if (e != null) {
                            val nd = "2026-05-%02d".format(1 + (editSeq++ % 28))
                            val id = if (e is Model.D) e.id else (e as Model.P).id
                            if (repo.editEntryDate(id, nd) is Result.Ok) { if (e is Model.D) e.date = nd else (e as Model.P).date = nd }
                        } }
                }
                val st = repo.walletState(c, Side.RECEIVABLE, cur)
                assertEquals("$tag ordered open debts (a collect that settles the wrong debt fails here)", m.openList(), st.openDebts)
                assertEquals("$tag owed", m.owed(), st.openDebts.sumOf { it.second })
                assertEquals("$tag held", m.held(), st.total)
                assertEquals("$tag manual credit", m.manual(), st.manualCredit)
                assertEquals("$tag net balance", m.net(), repo.balance(c, R, cur))
                assertEquals("$tag owed - held = net", m.net(), st.openDebts.sumOf { it.second } - st.total)
            }
        }
    }

    /** Collecting part of the credit: only that much moves, the rest stays held, a second collect finishes it. */
    @Test fun collectingPartOfTheCreditMovesOnlyThatMuch() {
        val small = debt(1_000, "2026-01-02")
        debt(6_000, "2026-01-06")
        manualCredit(leftover = 6_000, placedOn = small.id)
        assertEquals(2_500L, repo.collectFromWallet(cust, Side.RECEIVABLE, "YER", Minor(2_500)).ok())
        assertEquals(3_500L, open()); assertEquals(3_500L, held())
        assertEquals(3_500L, repo.collectFromWallet(cust, Side.RECEIVABLE, "YER", Minor(9_999)).ok())
        assertEquals(0L, open()); assertEquals(0L, held())
    }

    /**
     * Voiding a placement turns its payment back into an automatic one, whose whole amount then covers open debts at
     * once. P = 100 with 60 placed on D1; D2 = 50 is open and 40 is held. After the void the 40 pays D2 down: D2 open
     * 10, held 0, in one step. The net balance does not move. Consistent with the rule, and silent on screen today.
     */
    @Test fun voidingAPlacementLetsThePaymentCoverOpenDebtsAtOnce() {
        val d1 = debt(60, "2026-01-02")
        val pay = repo.recordPayment(cust, R, "YER", Minor(100), "2026-01-03").ok()
        repo.allocate(pay.id, d1.id, Minor(60)).ok()
        debt(50, "2026-01-04")
        assertEquals(50L, open()); assertEquals(40L, held())
        val net = repo.balance(cust, R, "YER")
        repo.voidAllocation(db.ledgerDao().allAllocations().single().id).ok()
        assertEquals(10L, open()); assertEquals(0L, held())
        assertEquals(net, repo.balance(cust, R, "YER"))
    }

    /**
     * A placement made inside a period on a debt dated AFTER the period. The statement ending on 31 January lists only
     * the debt of 2 January, and the January figures are: owed 0, wallet 40 (60 owed, 100 paid). The placement of 40 on
     * the February debt must not shrink that wallet. This records what the statement says today.
     */
    @Test fun aPlacementOnALaterDebtDoesNotShrinkThePeriodsWallet() {
        fun at(date: String) = java.time.LocalDate.parse(date).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        debt(60, "2026-01-02")
        val pay = repo.recordPayment(cust, R, "YER", Minor(100), "2026-01-10").ok()
        val feb = debt(50, "2026-02-05")
        tick = at("2026-01-20")
        repo.allocate(pay.id, feb.id, Minor(40)).ok()
        val w = Store(db, Mode.BUSINESS).snapshot().wallet(cust, Side.RECEIVABLE, "YER", "2026-01-31")
        assertEquals("what the January statement prints as the wallet", 40L, w.total)
        assertEquals("nothing of it is a hand placement", 0L, w.manualCredit)
        assertEquals("and nothing is owed in January", 0L, w.openDebts.sumOf { it.second })
    }

    /**
     * The payment's own "edit distribution" screen rewrites its rows. Saving it without touching a wallet placement must
     * keep that placement a wallet one, so the debt still says where its money came from; changing the amount makes it
     * the merchant's own placement. The totals are the same either way.
     */
    @Test fun savingThePaymentDistributionUnchangedKeepsTheWalletLabel() {
        val small = debt(1_000, "2026-01-02")
        val big = debt(6_000, "2026-01-06")
        manualCredit(leftover = 6_000, placedOn = small.id)
        assertEquals(6_000L, repo.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok())
        val pay = db.ledgerDao().allAllocations().first { it.origin == AllocationEntity.ORIGIN_WALLET }.paymentEntryId
        val same = db.ledgerDao().activeAllocationsOfPayment(pay).associate { it.debtEntryId to Minor(it.amountMinor) }
        repo.replaceAllocations(pay, same).ok()
        assertEquals(6_000L, Store(db, Mode.BUSINESS).walletPlacedOn(big.id))
        assertEquals(1, db.ledgerDao().activeAllocationsOfPayment(pay).count { it.origin == AllocationEntity.ORIGIN_WALLET })
        // Changing the amount is the merchant's own placement.
        repo.replaceAllocations(pay, same + (big.id to Minor(5_000))).ok()
        assertEquals(0L, Store(db, Mode.BUSINESS).walletPlacedOn(big.id))
    }

    /**
     * One debt holding BOTH a hand row and a wallet row from the same payment, then an unchanged save of the distribution
     * screen. The screen shows one amount per debt, so it saves one row per debt: the two rows become one, and because
     * the old rows carried two origins the single row is a hand placement. Totals are untouched; what changes is the
     * label: walletPlacedOn reads 0 afterwards although 2,000 of that debt did come from the wallet. Recorded as it is.
     */
    @Test fun aDebtWithBothAHandRowAndAWalletRowKeepsItsTotalsOnAnUnchangedSave() {
        val d = debt(3_000, "2026-01-02")
        val pay = repo.recordPayment(cust, R, "YER", Minor(7_000), "2026-01-01").ok()
        repo.allocate(pay.id, d.id, Minor(1_000)).ok()
        assertEquals(2_000L, repo.collectFromWallet(cust, Side.RECEIVABLE, "YER", Minor(2_000)).ok())
        assertEquals(2_000L, Store(db, Mode.BUSINESS).walletPlacedOn(d.id))
        val before = repo.walletState(cust, Side.RECEIVABLE, "YER")
        val same = db.ledgerDao().activeAllocationsOfPayment(pay.id).groupBy { it.debtEntryId }.mapValues { (_, v) -> Minor(v.sumOf { it.amountMinor }) }
        assertEquals(mapOf(d.id to Minor(3_000)), same)
        repo.replaceAllocations(pay.id, same).ok()
        val after = repo.walletState(cust, Side.RECEIVABLE, "YER")
        assertEquals(before.total, after.total)
        assertEquals(before.manualCredit, after.manualCredit)
        assertEquals(before.openDebts.sumOf { it.second }, after.openDebts.sumOf { it.second })
        assertEquals(3_000L, db.ledgerDao().activeAllocationsOfPayment(pay.id).sumOf { it.amountMinor })
        assertEquals("the two rows became one hand row", 1, db.ledgerDao().activeAllocationsOfPayment(pay.id).size)
        assertEquals("the wallet label is lost on a mixed debt", 0L, Store(db, Mode.BUSINESS).walletPlacedOn(d.id))
    }

    /** A two-debt wallet payment where the merchant changes only one amount: only that debt becomes a hand placement. */
    @Test fun changingOneOfTwoWalletDebtsMakesOnlyThatOneManual() {
        val small = debt(1_000, "2026-01-02")
        val b1 = debt(2_000, "2026-01-06")
        val b2 = debt(4_000, "2026-01-07")
        val pay = repo.recordPayment(cust, R, "YER", Minor(7_000), "2026-01-01").ok()
        repo.allocate(pay.id, small.id, Minor(1_000)).ok()
        assertEquals(6_000L, repo.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok())
        val same = db.ledgerDao().activeAllocationsOfPayment(pay.id).associate { it.debtEntryId to Minor(it.amountMinor) }
        assertEquals(2_000L, Store(db, Mode.BUSINESS).walletPlacedOn(b1.id)); assertEquals(4_000L, Store(db, Mode.BUSINESS).walletPlacedOn(b2.id))
        repo.replaceAllocations(pay.id, same + (b2.id to Minor(3_000))).ok()
        assertEquals("unchanged debt keeps the wallet label", 2_000L, Store(db, Mode.BUSINESS).walletPlacedOn(b1.id))
        assertEquals("the changed debt is the merchant's own", 0L, Store(db, Mode.BUSINESS).walletPlacedOn(b2.id))
        val rows = db.ledgerDao().activeAllocationsOfPayment(pay.id)
        assertEquals(AllocationEntity.ORIGIN_MANUAL, rows.first { it.debtEntryId == b2.id }.origin)
        assertEquals(3_000L, rows.first { it.debtEntryId == b2.id }.amountMinor)
        assertEquals(AllocationEntity.ORIGIN_WALLET, rows.first { it.debtEntryId == b1.id }.origin)
    }

    /**
     * A wallet collect takes no date: a placement row is stamped with the moment it was made, because a period statement
     * reads that moment to decide whether the placement existed on the statement's last day. A date typed by the merchant
     * would move the placement into a statement he already printed. The edit log line carries no date either.
     */
    @Test fun aWalletCollectIsStampedWithTheMomentItWasMadeAndLogsNoDate() {
        val small = debt(1_000, "2026-01-02")
        debt(6_000, "2026-01-06")
        manualCredit(leftover = 6_000, placedOn = small.id)
        assertEquals(6_000L, repo.collectFromWallet(cust, Side.RECEIVABLE, "YER").ok())
        val row = db.ledgerDao().auditRecent(10).first { it.action == "wallet.collect" }
        assertTrue(row.afterJson.orEmpty(), !row.afterJson.orEmpty().contains("\"date\""))
    }
}
