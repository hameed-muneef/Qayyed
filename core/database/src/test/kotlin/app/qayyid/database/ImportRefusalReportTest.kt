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

/** A shared-box import the database refuses keeps its outcome and also reports why, to the sink every write path uses. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImportRefusalReportTest {
    private lateinit var dbA: QayyidDatabase
    private lateinit var dbB: QayyidDatabase
    private lateinit var a: LedgerRepository
    private lateinit var b: LedgerRepository
    private var now = 1_000_000L
    private var idSeq = 0
    private val box = "box-1"
    private val seen = mutableListOf<Throwable>()

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        dbA = QayyidDatabaseFactory.inMemoryForTests(ctx)
        dbB = QayyidDatabaseFactory.inMemoryForTests(ctx)
        a = LedgerRepository(dbA, clock = { TestClock.at(now) }, newId = { "a-${++idSeq}" })
        b = LedgerRepository(dbB, clock = { TestClock.at(now) }, newId = { "b-${++idSeq}" })
        for (r in listOf(a, b)) { r.setupBusiness("Shop", "YE", listOf("YER")); r.ensureBox(box, "دفتر المحل") }
        now += 1000
        StorageRefusals.listen("") { seen.add(it) }
    }

    @After fun tearDown() { StorageRefusals.forget(""); dbA.close(); dbB.close() }

    @Test fun aRefusedImportIsStillTheLedgerOutcomeAndTheCauseIsReported() {
        val cust = (a.addParty("علي", null, isCustomer = true, isSupplier = false) as Result.Ok).value; now += 1000
        a.recordDebt(cust, Side.RECEIVABLE, "YER", Minor(1_000), "2026-12-01"); now += 1000
        val file = a.exportBox(box, "dev-a", "هاتف أ", now, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)
        dbB.openHelper.writableDatabase.execSQL("CREATE TRIGGER refuse_entry BEFORE INSERT ON ledger_entry BEGIN SELECT RAISE(ABORT, 'refused'); END")
        val o = b.importBox(file, box, "dev-b", "هاتف ب", now)
        assertEquals("the outcome the merchant reads is unchanged", LedgerRepository.Refusal.LEDGER, o.refusal)
        assertEquals("the cause was reported once", 1, seen.size)
        assertTrue("and it is the database's own exception", seen[0] is android.database.sqlite.SQLiteConstraintException)
        assertEquals("nothing was imported", 0, dbB.ledgerDao().allEntries().size)
    }

    /**
     * The database itself will not hold an entry in a currency this book has no enabled row for (the entry_shape trigger in
     * QayyidDatabase). The shared-box import writes the file's rows straight through the DAO, so this is the case that would
     * otherwise land money in a currency no screen counts: the file is refused whole and the book is left as it was.
     */
    @Test fun anEntryInACurrencyThisBookDoesNotHaveIsRefusedWhole() {
        val cust = (a.addParty("علي", null, isCustomer = true, isSupplier = false) as Result.Ok).value; now += 1000
        // A write enables the currency it is written in, but only through useCurrency: that is the flag the app's own save path
        // passes (Store.addDebt, Store.kt:526). The repository's recordDebt defaults it to false, and without it the debt is
        // refused for the currency the book does not have yet, which is what this line proves before anything else runs.
        val wrote = a.recordDebt(cust, Side.RECEIVABLE, "SAR", Minor(45_000), "2026-12-01", useCurrency = true)
        assertTrue("the SAR debt was refused: " + wrote, wrote is Result.Ok); now += 1000
        assertEquals("the writing book holds SAR", "SAR", dbA.ledgerDao().currency("SAR")?.code)
        val file = a.exportBox(box, "dev-a", "هاتف أ", now, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)
        // This phone has never had SAR: no row at all, so the imported entry has no enabled currency to land on.
        assertEquals("the importing book has no SAR row", null, dbB.ledgerDao().currency("SAR"))
        val o = b.importBox(file, box, "dev-b", "هاتف ب", now)
        assertEquals("the refusal the merchant reads is the ledger one", LedgerRepository.Refusal.LEDGER, o.refusal)
        assertEquals("no entry landed", 0, dbB.ledgerDao().allEntries().size)
        assertEquals("and the customer in the same file did not land either", 0, dbB.ledgerDao().allParties().size)
    }

    @Test fun aBugDuringImportIsItsOwnOutcomeNotADatabaseRefusal() {
        val cust = (a.addParty("علي", null, isCustomer = true, isSupplier = false) as Result.Ok).value; now += 1000
        a.recordDebt(cust, Side.RECEIVABLE, "YER", Minor(1_000), "2026-12-01"); now += 1000
        val file = a.exportBox(box, "dev-a", "هاتف أ", now, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)
        val bugged = LedgerRepository(dbB, clock = { TestClock.at(throw IllegalStateException("a bug, not the database")) }, newId = { "b-${++idSeq}" })
        val o = bugged.importBox(file, box, "dev-b", "هاتف ب", now)
        assertEquals(LedgerRepository.Refusal.UNEXPECTED, o.refusal)
        assertEquals("the cause was reported once", 1, seen.size)
        assertTrue(seen[0] is IllegalStateException)
        assertEquals("nothing was imported", 0, dbB.ledgerDao().allEntries().size)
    }

    @Test fun aCancelledImportIsNotAnOutcomeAtAll() {
        val cust = (a.addParty("علي", null, isCustomer = true, isSupplier = false) as Result.Ok).value; now += 1000
        a.recordDebt(cust, Side.RECEIVABLE, "YER", Minor(1_000), "2026-12-01"); now += 1000
        val file = a.exportBox(box, "dev-a", "هاتف أ", now, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)
        val cancelled = LedgerRepository(dbB, clock = { TestClock.at(throw java.util.concurrent.CancellationException("cancelled")) }, newId = { "b-${++idSeq}" })
        try { cancelled.importBox(file, box, "dev-b", "هاتف ب", now); org.junit.Assert.fail("a cancellation was turned into an outcome") }
        catch (e: kotlin.coroutines.cancellation.CancellationException) { /* goes on up */ }
        assertEquals("nothing was imported", 0, dbB.ledgerDao().allEntries().size)
    }

    @Test fun aStaleIdIsARefusalNotACrash() {
        assertTrue(a.outstanding("no-such-debt") is Result.Err)
        assertTrue(a.unallocated("no-such-payment") is Result.Err)
    }
}
