package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.domain.LedgerError
import app.qayyid.domain.Result
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A write the database refuses after the domain checks passed comes back as a result, and leaves nothing behind. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StorageRefusalTest {
    private lateinit var db: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private var tick = 1_000L
    private var idSeq = 0

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = QayyidDatabaseFactory.inMemoryForTests(ctx)
        repo = LedgerRepository(db, clock = { TestClock.at(++tick) }, newId = { "id-${++idSeq}" })
        repo.setupBusiness("Shop", "YE", listOf("YER"))
    }

    @After fun tearDown() { db.close() }

    @Test fun aTriggerRefusalIsTheBooksRefusalAndNothingIsWritten() {
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER refuse_party BEFORE INSERT ON party BEGIN SELECT RAISE(ABORT, 'refused'); END")
        val before = db.ledgerDao().allParties().size
        val r = repo.addParty("علي", null, isCustomer = true, isSupplier = false)
        assertEquals(LedgerError.RefusedByBook, (r as Result.Err).error)
        assertEquals("the rolled-back write left no party", before, db.ledgerDao().allParties().size)
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER refuse_party")
        assertTrue("the repository still works afterwards", repo.addParty("علي", null, isCustomer = true, isSupplier = false) is Result.Ok)
    }

    @Test fun theRefusedExceptionReachesWhoeverIsListening() {
        val seen = mutableListOf<Throwable>()
        StorageRefusals.listen("") { seen.add(it) }
        try {
            db.openHelper.writableDatabase.execSQL("CREATE TRIGGER refuse_party BEFORE INSERT ON party BEGIN SELECT RAISE(ABORT, 'refused'); END")
            val r = repo.addParty("علي", null, isCustomer = true, isSupplier = false)
            assertEquals(LedgerError.RefusedByBook, (r as Result.Err).error)
            assertEquals("the refusal was reported once, and once only", 1, seen.size)
            assertTrue("what was reported is the database's own exception", seen[0] is android.database.sqlite.SQLiteException)
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER refuse_party")
            val ok = repo.addParty("علي", null, isCustomer = true, isSupplier = false)
            assertTrue("a write that is not refused reports nothing", ok is Result.Ok && seen.size == 1)
        } finally {
            StorageRefusals.forget("")
        }
    }

    @Test fun aListenerThatThrowsCannotReplaceTheRefusal() {
        StorageRefusals.listen("") { throw IllegalStateException("the log itself failed") }
        try {
            db.openHelper.writableDatabase.execSQL("CREATE TRIGGER refuse_party BEFORE INSERT ON party BEGIN SELECT RAISE(ABORT, 'refused'); END")
            val r = repo.addParty("علي", null, isCustomer = true, isSupplier = false)
            assertEquals("the caller still gets the refusal, not the listener's exception", LedgerError.RefusedByBook, (r as Result.Err).error)
        } finally {
            StorageRefusals.forget("")
        }
    }

    @Test fun aRefusedSetupIsTheBooksRefusalAndIsReported() {
        val seen = mutableListOf<Throwable>()
        StorageRefusals.listen("") { seen.add(it) }
        try {
            db.openHelper.writableDatabase.execSQL("CREATE TRIGGER refuse_business BEFORE INSERT ON business BEGIN SELECT RAISE(ABORT, 'refused'); END")
            val r = repo.setupBusiness("Other", "YE", listOf("YER"))
            assertEquals(LedgerError.RefusedByBook, (r as Result.Err).error)
            assertEquals(1, seen.size)
        } finally {
            StorageRefusals.forget("")
        }
    }

    @Test fun aRefusedFxImportIsReportedAndThrownSoTheCallerNeverMarksItDone() {
        val seen = mutableListOf<Throwable>()
        StorageRefusals.listen("") { seen.add(it) }
        try {
            db.openHelper.writableDatabase.execSQL("CREATE TRIGGER refuse_fx BEFORE INSERT ON fx_rate BEGIN SELECT RAISE(ABORT, 'refused'); END")
            val thrown = try { repo.importFxIfEmpty(mapOf("SAR" to 1_000_000L), mapOf("SAR" to "2026-01-01"), "YER"); null } catch (e: android.database.sqlite.SQLiteException) { e }
            assertTrue("a normal return would read as nothing to import", thrown != null)
            assertEquals("and the cause is in the failure log once", 1, seen.size)
        } finally {
            StorageRefusals.forget("")
        }
    }
}
