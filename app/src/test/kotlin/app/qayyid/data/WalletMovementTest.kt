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
    private var tick = 1_000L
    private var idSeq = 0
    private lateinit var cust: String
    /** The save path the screens use: writing a debt there is what a merchant actually does. */
    private val store by lazy { Store(db) }

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = QayyidDatabaseFactory.inMemoryForTests(ctx)
        repo = LedgerRepository(db, clock = { ++tick }, newId = { "id-${++idSeq}" })
        repo.setupBusiness("Shop", "YE", listOf("YER", "SAR"))
        cust = (repo.addParty("Ali", null, isCustomer = true, isSupplier = false) as Result.Ok).value
    }

    @After fun tearDown() = db.close()

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun Result<*>.error(): LedgerError = (this as Result.Err).error
    private val R = Side.RECEIVABLE

    private fun deposit(amount: Long, date: String = "2026-01-01") = repo.recordWalletDeposit(cust, "YER", Minor(amount), date).ok()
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
    private fun open() = repo.walletState(cust, "YER").openDebts.sumOf { it.second }
    private fun held() = repo.walletState(cust, "YER").total

    @Test fun collectingFromAWalletSettlesTheDebtAndWritesNoPayment() {
        val small = debt(1_000, "2026-01-02")
        val big = debt(6_000, "2026-01-06")
        manualCredit(leftover = 6_000, placedOn = small.id)   // 7,000 paid, 1,000 placed: 6,000 credit sits still
        assertEquals(6_000L, held())
        assertEquals(6_000L, open())
        val netBefore = repo.balance(cust, R, "YER")
        assertEquals(6_000L, repo.collectFromWallet(cust, "YER").ok())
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
        assertEquals(LedgerError.NothingInWallet, repo.collectFromWallet(cust, "YER").error())
        assertEquals(6_000L, open())
        assertEquals(0L, held())
        assertTrue(db.ledgerDao().activeAllocationRowsOfDebt(d.id).isEmpty())
    }

    @Test fun aShortWalletPlacesWhatItHasAndLeavesTheRestOwed() {
        val small = debt(1_000, "2026-01-02")
        debt(6_000, "2026-01-06")
        manualCredit(leftover = 2_500, placedOn = small.id)
        assertEquals(2_500L, repo.collectFromWallet(cust, "YER").ok())
        assertEquals(3_500L, open())
        assertEquals(0L, held())
    }

    @Test fun theWalletNeverPlacesMoreThanTheCustomerHoldsOrOwes() {
        val small = debt(1_000, "2026-01-02")
        debt(4_000, "2026-01-06")
        manualCredit(leftover = 9_000, placedOn = small.id)
        // Asked for more than he owes: only the debt is settled and the rest stays in the wallet.
        assertEquals(4_000L, repo.collectFromWallet(cust, "YER", Minor(9_000)).ok())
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
        val placed = repo.collectFromWallet(cust, "YER").ok()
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
        val snapBefore = Store(db).snapshot()
        assertEquals(6_000L, snapBefore.wallet(cust, "YER", "2026-01-31").total)

        tick = at("2026-02-10")
        repo.voidAllocation(db.ledgerDao().allAllocations().single().id).ok()

        val after = Store(db).snapshot()
        assertEquals("the January statement changed after the fact", 6_000L, after.wallet(cust, "YER", "2026-01-31").total)
        // After the void the payment has no live rows, so today it is automatic pool money; in January it was still
        // a manual placement. The total is the same either way, so the kind of credit is what proves the date rule.
        assertEquals(0L, after.wallet(cust, "YER").manualCredit)
        assertEquals("January still sees the manual placement", 6_000L, after.wallet(cust, "YER", "2026-01-31").manualCredit)
    }

    @Test fun anAutomaticPaymentThatIsAlreadySpentIsNotWalletMoney() {
        // He paid 1,000 with no placements, then owes 1,300. The pool already covers 1,000 of it: open 300, held 0.
        debt(1_300, "2026-01-05")
        repo.recordPayment(cust, R, "YER", Minor(1_000), "2026-01-07").ok()
        assertEquals(300L, open())
        assertEquals(0L, held())
        assertEquals(LedgerError.NothingInWallet, repo.collectFromWallet(cust, "YER").error())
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
        assertEquals(40L, repo.walletState(cust, "YER").manualCredit)
        assertEquals(30L, open())
        assertEquals(30L, repo.collectFromWallet(cust, "YER").ok())
        assertEquals(0L, open())
        assertEquals(10L, held())
        assertTrue("the automatic payment was frozen into a manual one", db.ledgerDao().activeAllocationsOfPayment(p.id).isEmpty())
        assertEquals(0L, db.ledgerDao().activeAllocationRowsOfDebt(a.id).size.toLong())
    }

    /** Whatever order things happen in, collecting moves money only from manual credit and keeps the three figures honest. */
    @Test fun aRandomWalkNeverLetsACollectDisagreeWithTheWallet() {
        val rnd = java.util.Random(20261203L)
        repeat(60) { round ->
            val c = (repo.addParty("P$round", null, isCustomer = true, isSupplier = false) as Result.Ok).value
            val payments = ArrayList<String>(); val debts = ArrayList<String>()
            repeat(14) { step ->
                val date = "2026-02-%02d".format(1 + step)
                when (rnd.nextInt(4)) {
                    0 -> debts += repo.recordDebt(c, R, "YER", Minor(100L * (1 + rnd.nextInt(20))), date).ok().id
                    1 -> payments += repo.recordPayment(c, R, "YER", Minor(100L * (1 + rnd.nextInt(20))), date).ok().id
                    2 -> if (payments.isNotEmpty() && debts.isNotEmpty())
                        repo.allocate(payments[rnd.nextInt(payments.size)], debts[rnd.nextInt(debts.size)], Minor(100L * (1 + rnd.nextInt(5))))
                    else -> {
                        val before = repo.walletState(c, "YER"); val bal = repo.balance(c, R, "YER")
                        val owedBefore = before.openDebts.sumOf { it.second }
                        val r = repo.collectFromWallet(c, "YER")
                        val after = repo.walletState(c, "YER")
                        val expected = minOf(before.manualCredit, owedBefore)
                        if (expected == 0L) assertEquals("round $round step $step", LedgerError.NothingInWallet, r.error())
                        else {
                            assertEquals("round $round step $step placed", expected, r.ok())
                            assertEquals(owedBefore - expected, after.openDebts.sumOf { it.second })
                            assertEquals(before.total - expected, after.total)
                        }
                        assertEquals("net balance must not move", bal, repo.balance(c, R, "YER"))
                        assertEquals("owed - held = net", repo.balance(c, R, "YER"), after.openDebts.sumOf { it.second } - after.total)
                    }
                }
            }
        }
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
        val w = Store(db).snapshot().wallet(cust, "YER", "2026-01-31")
        assertEquals("what the January statement prints as the wallet", 40L, w.total)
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
        assertEquals(6_000L, repo.collectFromWallet(cust, "YER").ok())
        val pay = db.ledgerDao().allAllocations().first { it.origin == AllocationEntity.ORIGIN_WALLET }.paymentEntryId
        val same = db.ledgerDao().activeAllocationsOfPayment(pay).associate { it.debtEntryId to Minor(it.amountMinor) }
        repo.replaceAllocations(pay, same).ok()
        assertEquals(6_000L, Store(db).walletPlacedOn(big.id))
        assertEquals(1, db.ledgerDao().activeAllocationsOfPayment(pay).count { it.origin == AllocationEntity.ORIGIN_WALLET })
        // Changing the amount is the merchant's own placement.
        repo.replaceAllocations(pay, same + (big.id to Minor(5_000))).ok()
        assertEquals(0L, Store(db).walletPlacedOn(big.id))
    }
}
