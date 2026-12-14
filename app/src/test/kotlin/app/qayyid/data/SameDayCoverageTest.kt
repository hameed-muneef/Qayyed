package app.qayyid.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.database.LedgerRepository
import app.qayyid.database.QayyidDatabase
import app.qayyid.database.QayyidDatabaseFactory
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V8, end to end through the read path the screens use: which of two same-day debts an automatic payment covers.
 *
 * The rows are written with ids in the opposite order to the order they were written in, so a spread that tie-breaks by
 * id covers the wrong debt and the assertion fails. Nothing here is stored twice: the payment has no placement rows, so
 * it is automatic and spreads on read.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SameDayCoverageTest {
    private lateinit var db: QayyidDatabase
    private val day = "2026-03-01"

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = QayyidDatabaseFactory.inMemoryForTests(ctx)
        Store(db, Mode.BUSINESS).setup("Shop", "YE", listOf("YER"))
    }

    @After fun tearDown() { db.close() }

    private fun customer(): String = (Store(db, Mode.BUSINESS).addParty("عميل", null, true, false) as Result.Ok).value

    @Test fun theEarlierWrittenSameDayDebtIsCoveredFirstEvenWhenItsIdSortsLast() {
        val ids = ArrayDeque(listOf("z-written-first", "a-written-second", "p-1"))
        var tick = 1_000L
        val repo = LedgerRepository(db, clock = { TestClock.at(tick) }, newId = { ids.removeFirst() })
        val c = customer()
        repo.recordDebt(c, Side.RECEIVABLE, "YER", Minor(100), day)
        tick = 2_000L
        repo.recordDebt(c, Side.RECEIVABLE, "YER", Minor(200), day)
        repo.recordPayment(c, Side.RECEIVABLE, "YER", Minor(150), day)
        // 150 covers the 100 in full and leaves 150 on the 200; on the id order it would leave 50 and 100.
        assertEquals(listOf(day to 150L), Store(db, Mode.BUSINESS).snapshot().openDebts(c, Side.RECEIVABLE, "YER"))
    }

    @Test fun withTheSameWrittenTimeTheReferenceDecides() {
        val ids = ArrayDeque(listOf("z-written-first", "a-written-second", "p-1"))
        val repo = LedgerRepository(db, clock = { TestClock.at(1_000L) }, newId = { ids.removeFirst() })
        val c = customer()
        repo.recordDebt(c, Side.RECEIVABLE, "YER", Minor(100), day)
        repo.recordDebt(c, Side.RECEIVABLE, "YER", Minor(200), day)
        repo.recordPayment(c, Side.RECEIVABLE, "YER", Minor(150), day)
        assertEquals(listOf(day to 150L), Store(db, Mode.BUSINESS).snapshot().openDebts(c, Side.RECEIVABLE, "YER"))
    }

    @Test fun aStoredPlacementIsTheMerchantsInstructionAndDoesNotMove() {
        val ids = ArrayDeque(listOf("z-written-first", "a-written-second", "p-1", "p-2", "p-3"))
        var tick = 1_000L
        val repo = LedgerRepository(db, clock = { TestClock.at(tick) }, newId = { ids.removeFirst() })
        val c = customer()
        repo.recordDebt(c, Side.RECEIVABLE, "YER", Minor(100), day)
        tick = 2_000L
        val d2 = (repo.recordDebt(c, Side.RECEIVABLE, "YER", Minor(200), day) as Result.Ok).value.id
        // The merchant places the whole 150 on the LATER debt by hand. Stored rows stay as stored: nothing re-spreads.
        repo.recordPayment(c, Side.RECEIVABLE, "YER", Minor(150), day, mapOf(d2 to Minor(150)))
        // The 100 is still whole and the 200 has 50 left: the money went where the merchant put it, not to the older debt.
        assertEquals(listOf(day to 100L, day to 50L), Store(db, Mode.BUSINESS).snapshot().openDebts(c, Side.RECEIVABLE, "YER"))
    }
}
