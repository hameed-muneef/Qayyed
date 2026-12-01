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
 * Restore must refuse each of them with a RestoreFailedException for the intended reason (the live
 * database, which is only ever swapped after a verified restore, is never touched). Valid backups, including the exact
 * boundaries, must still round trip. Real user data is never touched: every database here is an in-memory test database.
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

    /**
     * Restore must throw RestoreFailedException for the intended reason. The verification runs after the rows are inserted, so staging may
     * still hold rows: by design the caller (BackupController.stage) discards the staging database on any failure, and the live database is
     * a different file that is only swapped in after a verified restore (see the instrumented preservation test).
     */
    private fun refused(reasonContains: String) {
        val out = ByteArrayOutputStream()
        BackupService(src).export(out, pw, rk, "test", now = 5L, iterations = 1000)
        val dst = QayyidDatabaseFactory.inMemoryStagingForTests(ctx).also { dbs += it }
        try { BackupService.restoreInto(dst, out.toByteArray(), Secret.Password(pw)); org.junit.Assert.fail("malformed backup was restored") }
        catch (e: RestoreFailedException) { assertTrue("reason was: " + e.reason, e.reason.contains(reasonContains)) }
    }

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
        refused("larger than their payment or debt")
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
        refused("join different accounts")
    }

    @Test fun referenceCounterBehindExistingReferences() {
        val c = repo.addParty("C1", null, true, false).ok()
        repo.recordDebt(c, R, "YER", Minor(100), "2026-01-01").ok()
        repo.recordDebt(c, R, "YER", Minor(100), "2026-01-02").ok()
        src.openHelper.writableDatabase.execSQL("UPDATE reference_counter SET next_value = 1")
        refused("counter is behind")
    }

    /** PENDING DECISION (not a repair): restore does not apply the app's amount cap today. This pins current behaviour only; see the owner decision on a hard refusal. */
    @Test fun amountAboveTheAppCapIsCurrentlyRestoredPendingDecision() {
        val c = repo.addParty("C1", null, true, false).ok()
        assertTrue(repo.recordDebt(c, R, "YER", Minor(10_000_000_000_001L), "2026-01-01") is Result.Err) // the app refuses it
        src.ledgerDao().insertEntry(LedgerEntryEntity("big", "D-BIG", "DEBT", c, "RECEIVABLE", "YER", 10_000_000_000_001L,
            10_000_000_000_001L, "2026-01-01", null, null, ++tick, null, null, "owner"))
        val (dst, _) = restore()
        assertEquals(10_000_000_000_001L, dst.ledgerDao().allEntries().first { it.id == "big" }.amountMinor)
    }

    @Test fun validBoundariesStillRoundTrip() {
        val c = repo.addParty("C1", null, true, false).ok()
        val d = repo.recordDebt(c, R, "YER", Minor(10_000_000_000_000L), "2026-01-01").ok()          // exactly the cap
        val p = repo.recordPayment(c, R, "YER", Minor(10_000_000_000_000L), "2026-01-02").ok()
        repo.allocate(p.id, d.id, Minor(6_000_000_000_000L)).ok()
        repo.allocate(p.id, d.id, Minor(4_000_000_000_000L)).ok()                                  // fully allocated, exactly equal
        val v = repo.recordDebt(c, R, "YER", Minor(500), "2026-01-03").ok()
        val v2 = repo.recordPayment(c, R, "YER", Minor(500), "2026-01-04").ok()
        val a = repo.allocate(v2.id, v.id, Minor(500)).ok()
        repo.voidAllocation(a).ok()                                                                  // a voided allocation does not count
        repo.allocate(v2.id, v.id, Minor(500)).ok()
        val (dst, r2) = restore()
        assertEquals(src.ledgerDao().allAllocations().size, dst.ledgerDao().allAllocations().size)
        assertTrue(r2.verifyAll().isEmpty())
        // counters are exactly one past the last reference: the next entry works and continues the sequence
        assertEquals(repo.recordDebt(c, R, "YER", Minor(1), "2026-02-01").ok().reference, r2.recordDebt(c, R, "YER", Minor(1), "2026-02-01").ok().reference)
    }
}
