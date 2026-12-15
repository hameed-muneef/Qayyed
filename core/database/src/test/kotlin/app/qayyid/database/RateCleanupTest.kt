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
 * The every-open rate cleanup. Rates are not stored any more, so a book that still carries them is cleaned on open: the delete
 * names the rate codes it removes, and it must be structurally unable to touch a ledger row. The second run is the dangerous
 * one - it must be a strict no-op - so it is covered explicitly.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RateCleanupTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private var tick = 1_000L

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    @Before fun setUp() {
        db = QayyidDatabaseFactory.inMemoryForTests(ctx)
        repo = LedgerRepository(db, clock = { TestClock.at(++tick) })
        repo.setupBusiness("متجر", "YE", listOf("YER", "SAR", "USD"))
        val p = repo.addParty("علي", "777", true, false).ok()
        repo.recordDebt(p, Side.RECEIVABLE, "YER", Minor(10_000), "2026-01-01").ok()
        repo.recordDebt(p, Side.RECEIVABLE, "SAR", Minor(5_050), "2026-01-02").ok()
        repo.recordPayment(p, Side.RECEIVABLE, "YER", Minor(4_000), "2026-01-03").ok()
        // The rates a book from before this change still carries.
        repo.setFxRate("SAR", 267_000_000L, "2026-01-02", "YER").ok()
        repo.setFxRate("USD", 530_000_000L, "2026-01-03", "YER").ok()
    }

    @After fun tearDown() = db.close()

    /** Every row of every table except the rates: the cleanup must leave all of it exactly as it was. */
    private fun everythingElse(): List<Any?> = db.ledgerDao().let {
        listOf(it.allBusiness(), it.allCurrencies(), it.allParties(), it.allEntries(), it.allAllocations(), it.allCounters(),
            it.auditAll().map { a -> listOf(a.seq, a.at, a.action, a.entityId, a.beforeJson, a.afterJson, a.prevHash.toList(), a.hash.toList()) })
    }

    @Test fun theCleanupDeletesTheRatesAndTouchesNothingElseTwiceOver() {
        assertEquals(2, db.ledgerDao().fxRateCount())
        val before = everythingElse()

        // First run: the rates go, everything else is byte-for-byte what it was.
        assertEquals("both rate records are named and removed", 2, repo.clearStoredRates())
        assertEquals(0, db.ledgerDao().fxRateCount())
        assertEquals("a ledger row changed during the cleanup", before, everythingElse())

        // Second run: the dangerous one. It must find nothing to delete and write nothing at all.
        val afterFirst = everythingElse()
        assertEquals("the second run found rates to delete", 0, repo.clearStoredRates())
        assertEquals(0, db.ledgerDao().fxRateCount())
        assertEquals("the second run changed a row", afterFirst, everythingElse())
    }

    @Test fun aBookWithNoRatesIsLeftAlone() {
        repo.clearStoredRates()
        val before = everythingElse()
        assertEquals(0, repo.clearStoredRates())
        assertEquals(before, everythingElse())
        assertTrue(db.ledgerDao().allEntries().isNotEmpty())
    }
}
