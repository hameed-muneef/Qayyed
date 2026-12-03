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
        repo = LedgerRepository(db, clock = { ++tick }, newId = { "id-${++idSeq}" })
        repo.setupBusiness("Shop", "YE", listOf("YER"))
    }

    @After fun tearDown() { db.close() }

    @Test fun aTriggerRefusalIsAStorageResultAndNothingIsWritten() {
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER refuse_party BEFORE INSERT ON party BEGIN SELECT RAISE(ABORT, 'refused'); END")
        val before = db.ledgerDao().allParties().size
        val r = repo.addParty("علي", null, isCustomer = true, isSupplier = false)
        assertEquals(LedgerError.Storage, (r as Result.Err).error)
        assertEquals("the rolled-back write left no party", before, db.ledgerDao().allParties().size)
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER refuse_party")
        assertTrue("the repository still works afterwards", repo.addParty("علي", null, isCustomer = true, isSupplier = false) is Result.Ok)
    }
}
