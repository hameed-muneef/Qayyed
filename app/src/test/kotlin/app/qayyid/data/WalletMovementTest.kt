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
     * The wider rule: a cancelled debt or payment is dropped from every statement path by the existing live() check,
     * which is not date-aware either. That is the book's existing behaviour for cancellations and is left alone here.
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
}
