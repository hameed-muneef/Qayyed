package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class EncryptionInstrumentedTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test fun keyIsStableAcrossCallsAndWrapped() {
        val ks = DatabaseKeyStore(ctx, alias = "qayyid_test_wrap", dbName = DatabaseKeyStore.BUSINESS_DB, keyFileName = DatabaseKeyStore.BUSINESS_KEY_FILE)
        val k1 = ks.getOrCreate()
        val k2 = DatabaseKeyStore(ctx, alias = "qayyid_test_wrap", dbName = DatabaseKeyStore.BUSINESS_DB, keyFileName = DatabaseKeyStore.BUSINESS_KEY_FILE).getOrCreate()
        assertEquals(32, k1.size)
        assertArrayEquals(k1, k2)
        // the stored file must not contain the raw key
        val raw = File(ctx.noBackupFilesDir, "db_key.bin").readBytes()
        assertFalse(String(raw, Charsets.ISO_8859_1).contains(String(k1, Charsets.ISO_8859_1)))
    }

    @Test fun databaseFileIsEncryptedAndReopensWithKeyOnly() {
        val name = "enc-test.db"
        ctx.deleteDatabase(name)
        val key = DatabaseKeyStore(ctx, alias = "qayyid_test_wrap", dbName = DatabaseKeyStore.BUSINESS_DB, keyFileName = DatabaseKeyStore.BUSINESS_KEY_FILE).getOrCreate()
        var db = QayyidDatabaseFactory.openEncrypted(ctx, name, key)
        var repo = LedgerRepository(db)
        repo.setupBusiness("Shop", "YE", listOf("YER"))
        val p = (repo.addParty("Ali", "777", true, false) as Result.Ok).value
        repo.recordDebt(p, Side.RECEIVABLE, "YER", Minor(12_345), "2026-01-01")
        db.close()

        val header = ByteArray(16).also { ctx.getDatabasePath(name).inputStream().use { s -> s.read(it) } }
        assertFalse("file is plain SQLite", String(header, Charsets.ISO_8859_1).startsWith("SQLite format 3"))
        assertFalse(String(ctx.getDatabasePath(name).readBytes(), Charsets.ISO_8859_1).contains("Ali"))

        db = QayyidDatabaseFactory.openEncrypted(ctx, name, key)
        repo = LedgerRepository(db)
        assertEquals(12_345, repo.balance(p, Side.RECEIVABLE, "YER"))
        assertTrue(repo.verifyAll().isEmpty())
        // triggers survive a reopen
        try { db.openHelper.writableDatabase.execSQL("DELETE FROM ledger_entry"); fail("delete accepted") } catch (_: Exception) { }
        db.close()

        val wrong = ByteArray(32) { 1 }
        try {
            val bad = QayyidDatabaseFactory.openEncrypted(ctx, name, wrong)
            LedgerRepository(bad).balance(p, Side.RECEIVABLE, "YER")
            fail("wrong key opened the database")
        } catch (_: Exception) { }
        ctx.deleteDatabase(name)
    }
}
