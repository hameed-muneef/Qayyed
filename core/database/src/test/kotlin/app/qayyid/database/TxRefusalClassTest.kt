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

/**
 * Which exception a refused write actually raises, and which result each class of failure becomes.
 *
 * The split in tx() rests on an assumption that is easy to state and easy to get wrong: that a trigger's RAISE(ABORT) arrives as a
 * SQLiteConstraintException and not merely as a SQLiteException. These cases establish it through the app's own reporting path - the
 * StorageRefusals listener, which is what tx() calls - rather than by assuming it, and then pin the other half: a database failure that is not a
 * constraint is still the phone's, and still maps to Storage.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TxRefusalClassTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: QayyidDatabase
    private lateinit var repo: LedgerRepository

    // A clock after every date these fixtures use: a date in the future is refused at entry now, and a fixture that trips that rule would die
    // before it reached the thing it is testing.
    @Before fun setUp() {
        // StorageRefusals is one object for the whole JVM, and a refusal reported with no listener waits under its tag until one registers.
        // A case in this class that trips a storage failure queues one, and the next case's `listen` would replay it: the refusal would be
        // counted twice and the "reported exactly once" assertion would fail on an order, not on a defect.
        StorageRefusals.forget("")
        db = QayyidDatabaseFactory.inMemoryForTests(ctx)
        repo = LedgerRepository(db, clock = { 1_800_000_000_000L })
        repo.setupBusiness("Shop", "YE", listOf("YER"))
    }

    @After fun tearDown() {
        StorageRefusals.forget("")
        db.close()
    }

    @Test fun aTriggerAbortArrivesAsAConstraintExceptionAndBecomesTheBooksRefusal() {
        val seen = mutableListOf<Throwable>()
        StorageRefusals.forget("")
        StorageRefusals.listen("") { seen.add(it) }
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER refuse_party BEFORE INSERT ON party BEGIN SELECT RAISE(ABORT, 'refused'); END")
        val r = repo.addParty("علي", null, isCustomer = true, isSupplier = false)
        assertEquals("a refused insert is the book's refusal, not the phone's", LedgerError.RefusedByBook, (r as Result.Err).error)
        assertEquals("and it is reported exactly once", 1, seen.size)
        assertTrue(
            "RAISE(ABORT) must arrive as a constraint exception, which is what the split keys on; it arrived as " + seen[0]::class.java.name,
            seen[0] is android.database.sqlite.SQLiteConstraintException,
        )
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER refuse_party")
    }

    @Test fun aFailureThatIsNotAConstraintIsStillThePhones() {
        // A table that is not there is a storage failure: the domain checks passed, and the same save fails the same way until the file is
        // repaired. It must not be dressed as the book refusing the value.
        db.openHelper.writableDatabase.execSQL("DROP TABLE party")
        val r = repo.addParty("علي", null, isCustomer = true, isSupplier = false)
        assertEquals(LedgerError.Storage, (r as Result.Err).error)
    }
}
