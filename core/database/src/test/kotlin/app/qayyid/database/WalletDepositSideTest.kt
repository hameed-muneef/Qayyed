package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A wallet deposit lands on the side of the party whose profile it was taken from.
 *
 * It used to land on the customer side always: recordWalletDeposit called recordPayment with Side.RECEIVABLE written in, and the profile's
 * side never reached it. On a supplier who is not a customer that meant the deposit was refused with AllocationMismatch - a ledger rule from
 * the other side of the book, for an action that has nothing to do with allocation. On a party who is both customer and supplier it was worse:
 * the deposit succeeded and was recorded as a receivable payment, so the money appeared as a credit on the customer side, the supplier's own
 * balance did not move, and the wallet he was looking at did not show it.
 *
 * Both cases are here because they fail differently: one errors, the other moves money silently.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WalletDepositSideTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dbs = mutableListOf<QayyidDatabase>()
    private var tick = 0L
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    @After fun tearDown() = dbs.forEach { it.close() }

    private fun repo(): LedgerRepository {
        val db = QayyidDatabaseFactory.inMemoryForTests(ctx); dbs += db
        val r = LedgerRepository(db, clock = { TestClock.at(tick++) })
        r.setupBusiness("Shop", "YE", listOf("YER"))
        return r
    }

    @Test fun aDepositOnASupplierLandsOnThePayableSide() {
        val repo = repo()
        val supplier = repo.addParty("S1", null, false, true).ok()
        repo.recordDebt(supplier, Side.PAYABLE, "YER", Minor(1000), "2026-01-01").ok()

        val deposit = repo.recordWalletDeposit(supplier, Side.PAYABLE, "YER", Minor(300), "2026-01-02").ok()

        assertEquals("the row is a payment on the side it was made from", Side.PAYABLE.name, deposit.side)
        assertEquals("and it is marked as a wallet deposit", LedgerEntryEntity.PURPOSE_WALLET_DEPOSIT, deposit.purpose)
        assertEquals("the bill he is owed is reduced by it", 700L, repo.balance(supplier, Side.PAYABLE, "YER"))
        assertEquals("nothing was written on the customer side", 0L, repo.balance(supplier, Side.RECEIVABLE, "YER"))
        // The deposit went onto his bill, which is what a wallet deposit is for, so no credit is left over: the wallet's own rule spends
        // the pool on open debts first. What must be true is that the money is on the side he deposited from and nowhere else.
        assertEquals("the deposit went onto the bill, so no credit stands", 0L, repo.walletState(supplier, Side.PAYABLE, "YER").total)
        assertEquals("while the customer-side wallet is empty", 0L, repo.walletState(supplier, Side.RECEIVABLE, "YER").total)
        assertEquals("and the bill he is owed is what is left", 700L, repo.walletState(supplier, Side.PAYABLE, "YER").openDebts.sumOf { it.second })
    }

    @Test fun aDepositWithNoBillStandsAsCreditOnThatSide() {
        val repo = repo()
        val supplier = repo.addParty("S2", null, false, true).ok()

        repo.recordWalletDeposit(supplier, Side.PAYABLE, "YER", Minor(300), "2026-01-02").ok()

        assertEquals("with nothing owed, the deposit stands as credit on the side it was made from", 300L,
            repo.walletState(supplier, Side.PAYABLE, "YER").total)
        assertEquals("and not on the customer side", 0L, repo.walletState(supplier, Side.RECEIVABLE, "YER").total)
    }

    @Test fun aDepositOnAPartyWhoIsBothDoesNotSlipToTheOtherSide() {
        val repo = repo()
        val both = repo.addParty("B1", null, true, true).ok()
        repo.recordDebt(both, Side.PAYABLE, "YER", Minor(1000), "2026-01-01").ok()

        repo.recordWalletDeposit(both, Side.PAYABLE, "YER", Minor(300), "2026-01-02").ok()

        assertEquals("the supplier side carries it", 700L, repo.balance(both, Side.PAYABLE, "YER"))
        assertEquals("and the customer side is untouched", 0L, repo.balance(both, Side.RECEIVABLE, "YER"))
        assertEquals("nothing stands as a customer-side credit", 0L, repo.walletState(both, Side.RECEIVABLE, "YER").total)
        assertEquals("and the bill on the side he deposited from is what is left", 700L,
            repo.walletState(both, Side.PAYABLE, "YER").openDebts.sumOf { it.second })
    }
}
