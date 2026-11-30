package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.backup.Secret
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
import java.io.ByteArrayOutputStream

/**
 * What the real export and the real restore do with ledgers that the app's own code can never produce.
 *
 * Each case first proves that the normal app path (LedgerRepository) refuses the situation, then builds the situation
 * in a source database (by dropping the insert trigger in the test only), runs the real BackupService.export and the
 * real BackupService.restoreInto, and records what restore does today.
 *
 * The "restore accepts" assertions DESCRIBE current behaviour. They are not a decision that accepting is right: whether
 * restore should refuse these backups is the owner's call, and changing it means changing these assertions on purpose.
 * Real user data is never touched: every database here is an in-memory test database.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RestoreInvariantTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dbs = mutableListOf<QayyidDatabase>()
    private val pw = "pw-123".toCharArray()
    private val rk = ByteArray(32) { (it * 5).toByte() }
    private var tick = 1_000L
    private val R = Side.RECEIVABLE
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    private lateinit var src: QayyidDatabase
    private lateinit var repo: LedgerRepository

    @Before fun setUp() {
        src = QayyidDatabaseFactory.inMemoryForTests(ctx); dbs += src
        repo = LedgerRepository(src, clock = { ++tick })
        repo.setupBusiness("Shop", "YE", listOf("YER", "SAR"))
    }

    @After fun tearDown() = dbs.forEach { it.close() }

    private fun restore(): Pair<QayyidDatabase, LedgerRepository> {
        val out = ByteArrayOutputStream()
        BackupService(src).export(out, pw, rk, "test", now = 5L, iterations = 1000)
        val dst = QayyidDatabaseFactory.inMemoryStagingForTests(ctx).also { dbs += it }
        BackupService.restoreInto(dst, out.toByteArray(), Secret.Password(pw))
        return dst to LedgerRepository(dst)
    }

    private fun dropAllocationRules() = src.openHelper.writableDatabase.execSQL("DROP TRIGGER alloc_rules")

    private fun alloc(id: String, pay: String, debt: String, amount: Long) =
        src.ledgerDao().insertAllocation(AllocationEntity(id, pay, debt, amount, ++tick, null))

    @Test fun overAllocationInsideOneAccount() {
        val c = repo.addParty("C1", null, true, false).ok()
        val d = repo.recordDebt(c, R, "YER", Minor(1000), "2026-01-01").ok()
        val p = repo.recordPayment(c, R, "YER", Minor(400), "2026-01-02").ok()
        // the app refuses to allocate more than the payment
        assertEquals(Result.Err(LedgerError.AllocationExceedsPayment), repo.allocate(p.id, d.id, Minor(401)))
        repo.allocate(p.id, d.id, Minor(300)).ok()
        assertEquals(Result.Err(LedgerError.AllocationExceedsPayment), repo.allocate(p.id, d.id, Minor(101)))
        // a backup whose allocations exceed the payment (300 + 300 > 400)
        dropAllocationRules(); alloc("A2", p.id, d.id, 300)
        val (_, r2) = restore()
        // current behaviour: restore accepts it and the per-account identity still holds
        assertTrue(r2.verifyAll().isEmpty())
    }

    @Test fun allocationAcrossTwoCustomers() {
        val a = repo.addParty("A", null, true, false).ok()
        val b = repo.addParty("B", null, true, false).ok()
        val da = repo.recordDebt(a, R, "YER", Minor(400), "2026-01-01").ok()
        val db = repo.recordDebt(b, R, "YER", Minor(400), "2026-01-01").ok()
        val pa = repo.recordPayment(a, R, "YER", Minor(400), "2026-01-02").ok()
        val pb = repo.recordPayment(b, R, "YER", Minor(400), "2026-01-02").ok()
        // the app refuses to settle B's debt with A's payment
        assertEquals(Result.Err(LedgerError.AllocationMismatch), repo.allocate(pa.id, db.id, Minor(400)))
        dropAllocationRules(); alloc("X1", pa.id, db.id, 400); alloc("X2", pb.id, da.id, 400)
        val (dst, r2) = restore()
        // current behaviour: restore accepts the crossed allocations
        assertEquals(2, dst.ledgerDao().allAllocations().size)
        assertTrue(r2.verifyAll().isEmpty())
    }

    @Test fun referenceCounterBehindExistingReferences() {
        val c = repo.addParty("C1", null, true, false).ok()
        repo.recordDebt(c, R, "YER", Minor(100), "2026-01-01").ok()
        repo.recordDebt(c, R, "YER", Minor(100), "2026-01-02").ok()
        src.openHelper.writableDatabase.execSQL("UPDATE reference_counter SET next_value = 1")
        val (dst, r2) = restore()
        val before = dst.ledgerDao().allEntries().size
        // what the next entry does after such a restore: it must never silently duplicate a reference
        val res = runCatching { r2.recordDebt(c, R, "YER", Minor(100), "2026-01-03") }
        assertTrue("next entry after a low counter: " + res, res.isFailure || res.getOrNull() is Result.Err)
        assertEquals(before, dst.ledgerDao().allEntries().size)
        assertEquals(before, dst.ledgerDao().allEntries().map { it.reference }.toSet().size)
    }

    @Test fun amountAboveTheAppCapIsRestored() {
        val c = repo.addParty("C1", null, true, false).ok()
        // the app refuses it
        assertTrue(repo.recordDebt(c, R, "YER", Minor(10_000_000_000_001L), "2026-01-01") is Result.Err)
        src.ledgerDao().insertEntry(LedgerEntryEntity("big", "D-BIG", "DEBT", c, "RECEIVABLE", "YER", 10_000_000_000_001L,
            10_000_000_000_001L, "2026-01-01", null, null, ++tick, null, null, "owner"))
        val (dst, _) = restore()
        // current behaviour: restore accepts an amount above the cap the app enforces for new entries
        assertEquals(10_000_000_000_001L, dst.ledgerDao().allEntries().first { it.id == "big" }.amountMinor)
    }
}
