package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.backup.Secret
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Restore over a database that already holds data, on real encrypted files: the old files move to previous-*,
 * a failed or interrupted restore rolls back, the undo copy expires only after the grace period, and finish()
 * commits (no rollback at the next start).
 */
@RunWith(AndroidJUnit4::class)
class RestoreOverExistingDataInstrumentedTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val active = "rx-active.db"; private val staged = "rx-staged.db"; private val source = "rx-source.db"
    private val previous = "previous-$active"
    private val key = ByteArray(32) { 42 }
    private val dir: File get() = ctx.getDatabasePath(active).parentFile!!
    private val names get() = listOf(active, staged, source, previous, "older-$previous")

    @Before fun clean() { names.forEach { ctx.deleteDatabase(it) }; File(dir, "swap.pending").delete() }
    @After fun cleanAfter() = clean()

    /** Opens [name], books one customer owing [minor] YER, closes it; returns the party id. */
    private fun seed(name: String, minor: Long): String {
        val db = QayyidDatabaseFactory.openEncrypted(ctx, name, key)
        val repo = LedgerRepository(db)
        repo.setupBusiness("Shop", "YE", listOf("YER"))
        val p = (repo.addParty("Ali", "777", true, false) as Result.Ok).value
        repo.recordDebt(p, Side.RECEIVABLE, "YER", Minor(minor), "2026-01-01")
        db.close()
        return p
    }

    private fun balanceOf(name: String, party: String): Long {
        val db = QayyidDatabaseFactory.openEncrypted(ctx, name, key)
        try { return LedgerRepository(db).balance(party, Side.RECEIVABLE, "YER") } finally { db.close() }
    }

    /** Backs up [source] (data B) and restores it into a staging file next to the active database (data A). */
    private fun stageBackupOfSource() {
        val src = QayyidDatabaseFactory.openEncrypted(ctx, source, key)
        val out = ByteArrayOutputStream()
        BackupService(src).export(out, "pw".toCharArray(), ByteArray(32) { 5 }, "test", iterations = 1000, mode = app.qayyid.backup.BackupMode.BUSINESS)
        src.close()
        val st = QayyidDatabaseFactory.openEncryptedStaging(ctx, staged, key)
        BackupService.restoreInto(st, out.toByteArray(), Secret.Password("pw".toCharArray()), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        st.close()
    }

    @Test fun swapOverExistingDataKeepsPreviousAndRollbackBringsItBack() {
        val a = seed(active, 100); val b = seed(source, 999)
        stageBackupOfSource()

        DatabaseSwap.swap(dir, active, staged, keyStagedHere = false)
        assertTrue("old data must be kept as previous-*", File(dir, previous).exists())
        assertFalse(File(dir, staged).exists())
        assertTrue("marker stays until finish()", File(dir, "swap.pending").exists())
        assertEquals(999, balanceOf(active, b))
        assertEquals("the undo copy still holds the old data", 100, balanceOf(previous, a))

        DatabaseSwap.rollback(dir, active)
        assertEquals("rollback puts the old data back", 100, balanceOf(active, a))
        assertFalse(File(dir, previous).exists())
    }

    @Test fun interruptedRestoreIsRolledBackAtNextStart() {
        val a = seed(active, 100); seed(source, 999)
        stageBackupOfSource()
        DatabaseSwap.swap(dir, active, staged, keyStagedHere = false) // never finished: marker still present
        assertTrue(DatabaseSwap.recover(dir, active, staged))
        assertEquals(100, balanceOf(active, a))
        assertFalse(File(dir, "swap.pending").exists())
    }

    @Test fun finishCommitsAndGraceExpiryDeletesOnlyAfterTheGracePeriod() {
        val a = seed(active, 100); val b = seed(source, 999)
        stageBackupOfSource()
        DatabaseSwap.swap(dir, active, staged, keyStagedHere = false)
        DatabaseSwap.finish(dir)
        assertFalse(File(dir, "swap.pending").exists())

        // next start: a finished restore is not rolled back, and the undo copy is still inside the grace period
        assertFalse(DatabaseSwap.recover(dir, active, staged))
        assertEquals(999, balanceOf(active, b))
        assertTrue(File(dir, previous).exists())
        assertEquals(100, balanceOf(previous, a))

        val at = File(dir, previous).lastModified()
        assertFalse(DatabaseSwap.expirePrevious(dir, active, now = at + DatabaseSwap.PREVIOUS_GRACE_MILLIS - 60_000))
        assertTrue(File(dir, previous).exists())
        assertTrue(DatabaseSwap.expirePrevious(dir, active, now = at + DatabaseSwap.PREVIOUS_GRACE_MILLIS + 60_000))
        assertFalse("undo copy gone after the grace period", File(dir, previous).exists())
        assertEquals("the restored data is untouched", 999, balanceOf(active, b))
    }

    @Test fun secondRestoreKeepsTheNewestUndoCopyAndFinishDropsTheOlderOne() {
        val a = seed(active, 100); val b = seed(source, 999)
        stageBackupOfSource()
        DatabaseSwap.swap(dir, active, staged, keyStagedHere = false); DatabaseSwap.finish(dir)
        // restore again over the restored data: previous-* is now the first restore's data, older-* is the original
        val st = QayyidDatabaseFactory.openEncryptedStaging(ctx, staged, key)
        val src = QayyidDatabaseFactory.openEncrypted(ctx, active, key)
        val out = ByteArrayOutputStream()
        BackupService(src).export(out, "pw".toCharArray(), ByteArray(32) { 5 }, "test", iterations = 1000, mode = app.qayyid.backup.BackupMode.BUSINESS)
        src.close()
        BackupService.restoreInto(st, out.toByteArray(), Secret.Password("pw".toCharArray()), expectMode = app.qayyid.backup.BackupMode.BUSINESS); st.close()
        DatabaseSwap.swap(dir, active, staged, keyStagedHere = false)
        assertTrue(File(dir, "older-$previous").exists())
        DatabaseSwap.finish(dir)
        assertFalse(File(dir, "older-$previous").exists())
        assertTrue(File(dir, previous).exists())
        assertEquals("previous-* is now the first restore's data", 999, balanceOf(previous, b))
        assertEquals("the original data (a) is gone from the undo copy", 0, balanceOf(previous, a))
    }

    private fun sha(f: File) = java.security.MessageDigest.getInstance("SHA-256").digest(f.readBytes()).toList()

    /** A malformed backup (over-allocated payment) is refused in staging and the populated live database is byte-for-byte untouched. */
    @Test fun refusedMalformedBackupLeavesPopulatedLiveDatabaseUntouched() {
        val a = seed(active, 100)
        val activeFile = ctx.getDatabasePath(active)
        val before = sha(activeFile)
        // source: one customer, debt 1000, payment 400, allocations 300 + 300 (the app's own trigger would refuse the second)
        val sdb = QayyidDatabaseFactory.openEncrypted(ctx, source, key)
        val srepo = LedgerRepository(sdb)
        srepo.setupBusiness("Shop", "YE", listOf("YER"))
        val p = (srepo.addParty("Bob", null, true, false) as Result.Ok).value
        val d = (srepo.recordDebt(p, Side.RECEIVABLE, "YER", Minor(1000), "2026-01-01") as Result.Ok).value
        val pay = (srepo.recordPayment(p, Side.RECEIVABLE, "YER", Minor(400), "2026-01-02") as Result.Ok).value
        srepo.allocate(pay.id, d.id, Minor(300))
        sdb.openHelper.writableDatabase.execSQL("DROP TRIGGER alloc_rules")
        sdb.ledgerDao().insertAllocation(AllocationEntity("A2", pay.id, d.id, 300, 9_999L, null))
        val out = ByteArrayOutputStream()
        BackupService(sdb).export(out, "pw".toCharArray(), ByteArray(32) { 5 }, "test", iterations = 1000, mode = app.qayyid.backup.BackupMode.BUSINESS)
        sdb.close()
        val st = QayyidDatabaseFactory.openEncryptedStaging(ctx, staged, key)
        try {
            BackupService.restoreInto(st, out.toByteArray(), Secret.Password("pw".toCharArray()), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
            org.junit.Assert.fail("malformed backup was restored")
        } catch (_: RestoreFailedException) { }
        st.close()
        assertEquals("live database file is unchanged", before, sha(activeFile))
        assertEquals("live data still reads and balances", 100, balanceOf(active, a))
        val live = QayyidDatabaseFactory.openEncrypted(ctx, active, key)
        try { assertTrue(LedgerRepository(live).verifyAll().isEmpty()); assertEquals(1, live.ledgerDao().allEntries().size) } finally { live.close() }
        assertFalse("no swap was started", File(dir, "swap.pending").exists())
        assertFalse("no undo copy was created", File(dir, previous).exists())
    }
}
