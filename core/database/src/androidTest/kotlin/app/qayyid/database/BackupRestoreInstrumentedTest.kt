package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.backup.Secret
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

/** Restore on a "new phone": the backup was made with database key A, the target uses a different key B. */
@RunWith(AndroidJUnit4::class)
class BackupRestoreInstrumentedTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test fun backupFromKeyARestoresIntoKeyBAndSwaps() {
        val active = "bk-active.db"; val staged = "bk-staged.db"
        listOf(active, staged, "previous-$active").forEach { ctx.deleteDatabase(it) }
        val keyA = ByteArray(32) { 11 }; val keyB = ByteArray(32) { 77 }

        var db = QayyidDatabaseFactory.openEncrypted(ctx, active, keyA)
        val repo = LedgerRepository(db)
        repo.setupBusiness("Shop", "YE", listOf("YER"))
        val p = (repo.addParty("Ali", "777", true, false) as Result.Ok).value
        repo.recordDebt(p, Side.RECEIVABLE, "YER", Minor(12_345), "2026-01-01")
        val out = ByteArrayOutputStream()
        BackupService(db).export(out, "pw-1".toCharArray(), ByteArray(32) { 5 }, "test", iterations = 1000, mode = app.qayyid.backup.BackupMode.BUSINESS)
        db.close()
        val file = out.toByteArray()
        val s = String(file, Charsets.ISO_8859_1)
        assertFalse("database key A leaked into the backup", s.contains(String(keyA, Charsets.ISO_8859_1)))

        // new phone: its own key B, staging without triggers
        val st = QayyidDatabaseFactory.openEncryptedStaging(ctx, staged, keyB)
        val summary = BackupService.restoreInto(st, file, Secret.Password("pw-1".toCharArray()), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(1L, summary.counts["ledger_entry"])
        st.close()
        ctx.deleteDatabase(active) // simulate the fresh install having no data; swap handles the general case too
        DatabaseSwap.swap(ctx.getDatabasePath(active).parentFile!!, active, staged, keyStagedHere = false)

        db = QayyidDatabaseFactory.openEncrypted(ctx, active, keyB)
        assertEquals(12_345, LedgerRepository(db).balance(p, Side.RECEIVABLE, "YER"))
        assertTrue(LedgerRepository(db).verifyAll().isEmpty())
        try { db.openHelper.writableDatabase.execSQL("DELETE FROM ledger_entry"); throw AssertionError("trigger missing") } catch (_: android.database.sqlite.SQLiteException) { }
        db.close()
        assertFalse(File(ctx.getDatabasePath(staged).path).exists())
    }
}
