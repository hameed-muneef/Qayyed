package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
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
import java.time.LocalDate

/**
 * A movement dated after today is refused at entry (owner, 14 Dec 2026: «ارفض التاريخ المستقبلي»), not kept as a pending line.
 *
 * The clock is fixed so "today" is the same on every run: 2026-12-14. Tomorrow is refused, today and yesterday are accepted, and nothing is
 * written when the refusal happens - a future row would reduce the open debt now and fall in no cash period until its date arrives.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FutureDateRefusalTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private val R = Side.RECEIVABLE
    private val today = LocalDate.parse("2026-12-14")
    private val todayMs = today.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    @Before fun setUp() {
        db = QayyidDatabaseFactory.inMemoryForTests(ctx)
        repo = LedgerRepository(db, clock = { todayMs })
        repo.setupBusiness("متجر", "YE", listOf("YER")).ok()
    }

    @After fun tearDown() = db.close()

    @Test
    fun aPaymentDatedTomorrowIsRefusedAndNothingIsWritten() {
        val p = repo.addParty("علي", "777", true, false).ok()
        val before = db.ledgerDao().entryCount()
        val r = repo.recordPayment(p, R, "YER", Minor(5_000), today.plusDays(1).toString())
        assertEquals(LedgerError.FutureDate, (r as Result.Err).error)
        assertEquals("no row was written", before, db.ledgerDao().entryCount())
        assertEquals("and no balance moved", 0L, repo.balance(p, R, "YER"))
    }

    @Test
    fun aDebtDatedTomorrowIsRefusedToo() {
        val p = repo.addParty("علي", "777", true, false).ok()
        val r = repo.recordDebt(p, R, "YER", Minor(5_000), today.plusDays(1).toString())
        assertEquals(LedgerError.FutureDate, (r as Result.Err).error)
        assertEquals(0L, repo.balance(p, R, "YER"))
    }

    @Test
    fun todayAndYesterdayAreAccepted() {
        val p = repo.addParty("علي", "777", true, false).ok()
        assertTrue(repo.recordDebt(p, R, "YER", Minor(5_000), today.toString()) is Result.Ok)
        assertTrue(repo.recordPayment(p, R, "YER", Minor(2_000), today.minusDays(1).toString()) is Result.Ok)
        assertEquals(3_000L, repo.balance(p, R, "YER"))
    }

    @Test
    fun editingADateIntoTheFutureIsRefusedAndLeavesTheRowAsItWas() {
        val p = repo.addParty("علي", "777", true, false).ok()
        val d = repo.recordDebt(p, R, "YER", Minor(5_000), today.toString()).ok()
        val r = repo.editEntryDate(d.id, today.plusDays(3).toString())
        assertEquals(LedgerError.FutureDate, (r as Result.Err).error)
        assertEquals("the row keeps its own date", today.toString(), db.ledgerDao().entry(d.id)!!.entryDate)
    }
}
