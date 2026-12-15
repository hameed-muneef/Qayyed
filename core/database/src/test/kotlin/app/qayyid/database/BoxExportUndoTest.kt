package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * An export that fails leaves the book exactly as it was: no stamp, so the day is still there to send. Encoding is the one
 * step that can fail after the rows are chosen, which is why the build takes it as a value here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BoxExportUndoTest {
    private lateinit var db: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private var now = 1_000_000L
    private var idSeq = 0
    private val box = "box-1"

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = QayyidDatabaseFactory.inMemoryForTests(ctx)
        repo = LedgerRepository(db, clock = { TestClock.at(now) }, newId = { "id-${++idSeq}" })
        repo.setupBusiness("Shop", "YE", listOf("YER"))
        repo.ensureBox(box, "دفتر المحل")
        now += 1000
    }

    @After fun tearDown() {
        db.close()
    }

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    @Test fun anExportThatFailsWhileEncodingLeavesNoStampAndTheDayCanStillGoOut() {
        val cust = repo.addParty("علي", null, isCustomer = true, isSupplier = false).ok()
        now += 1000
        val debt = repo.recordDebt(cust, Side.RECEIVABLE, "YER", Minor(10_000), "2026-12-01").ok()
        now += 1000

        val failed = try {
            repo.buildBoxFileFor(box, "dev-a", "هاتف أ", now, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE,
                encode = LedgerRepository.BoxEncoder { _, _, _ -> throw IOException("the file could not be written") })
            null
        } catch (e: IOException) {
            e
        }
        assertTrue("the export reports the failure instead of returning a file", failed != null)
        assertNull("an export that failed stamps nothing", db.ledgerDao().sharedOp(debt.id))
        assertEquals("and no row at all is recorded as exported", 0, db.ledgerDao().sharedOpCount())

        // The day was left untouched: the next export builds the same rows and earns its stamps.
        val good = repo.buildBoxFile(box, "dev-a", "هاتف أ", now, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)
        assertEquals(1, good.stamps.size)
        repo.applyStamps(good.stamps)
        assertNotNull("and the day goes out normally afterwards", db.ledgerDao().sharedOp(debt.id))
    }
}
