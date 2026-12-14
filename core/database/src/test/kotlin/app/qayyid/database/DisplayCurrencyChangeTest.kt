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
 * Changing the display currency must not write a rate table the app never reads. It used to rewrite every stored rate against the new
 * base, so the screen that says "no balance and no movement changes" was quietly rewriting a table while it said so. The change is now
 * recorded and the table is cleared: a rate filed under the old base is wrong for the new one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DisplayCurrencyChangeTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private var tick = 1_000L
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    @Before fun setUp() {
        db = QayyidDatabaseFactory.inMemoryForTests(ctx)
        repo = LedgerRepository(db, clock = { TestClock.at(++tick) })
        repo.setupBusiness("متجر", "YE", listOf("YER", "USD")).ok()
    }

    @After fun tearDown() = db.close()

    @Test fun changingTheDisplayCurrencyRecordsItAndLeavesNoSavedRateBehind() {
        repo.setFxRate("USD", 500_000L, "2026-12-01", "YER").ok()
        assertEquals("the rate was saved before the change", 1, db.ledgerDao().fxRateCount())

        repo.setFxBase("USD", "YER").ok()

        assertEquals("the display currency moved", "USD", db.ledgerDao().business()?.fxBase)
        assertEquals("and no rate was written against the new base", 0, db.ledgerDao().fxRateCount())
        assertTrue("the change is in the book's own log",
            db.ledgerDao().auditAll().any { it.action == "fx.base" })
    }

    @Test fun aBookWithNoRatesIsUnaffectedByAChangeOfDisplayCurrency() {
        repo.setFxBase("USD", "YER").ok()
        assertEquals(0, db.ledgerDao().fxRateCount())
        assertEquals("USD", db.ledgerDao().business()?.fxBase)
        // The ledger itself is untouched by a display-currency change: no balance moves.
        val p = repo.addParty("علي", "777", true, false).ok()
        repo.recordDebt(p, Side.RECEIVABLE, "YER", Minor(10_000), "2026-12-01").ok()
        assertEquals(10_000L, repo.balance(p, Side.RECEIVABLE, "YER"))
    }
}
