package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.backup.Secret
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore

/**
 * Lost database key, on a real Keystore: the wrap alias is deleted (or the key file removed), the state is classified,
 * and a restore brings in a new key together with the data. Nothing is deleted on the way (old files are kept as previous-*).
 */
@RunWith(AndroidJUnit4::class)
class KeyRecoveryInstrumentedTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val alias = "qayyid_test_wrap_recovery"
    private val name = "kr-active.db"; private val staged = "kr-staged.db"
    private val dbDir get() = ctx.getDatabasePath(name).parentFile!!
    private val keyDir get() = ctx.noBackupFilesDir
    private fun store() = DatabaseKeyStore(ctx, alias, name, DatabaseKeyStore.BUSINESS_KEY_FILE)
    private fun companion() = DatabaseSwap.Companion(File(keyDir, "db_key.bin"), File(keyDir, "db_key.new"), File(keyDir, "previous-db_key.bin"))

    private fun clean() {
        listOf(name, staged, "previous-$name", "older-previous-$name").forEach { ctx.deleteDatabase(it) }
        keyDir.listFiles { f -> f.name.startsWith("db_key") || f.name.contains("-db_key") }?.forEach { it.delete() }
        dbDir.listFiles { f -> f.name == "swap.pending" || f.name.startsWith("previous-$name") }?.forEach { it.delete() }
        keyDir.listFiles { f -> f.name.startsWith("unreadable-") }?.forEach { it.delete() }
        dbDir.listFiles { f -> f.name.startsWith("unreadable-") }?.forEach { it.delete() }
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.let { if (it.containsAlias(alias)) it.deleteEntry(alias) }
    }
    @Before fun before() = clean()
    @After fun after() = clean()

    private fun deleteAlias() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)

    private fun classifyOpen(): DbKeyProblem? = try { store().getOrCreate(); null } catch (e: Exception) { DbKeyProblem.classify(e) }

    /** Makes the database with one debt and returns its backup file. */
    private fun makeDataAndBackup(): Pair<ByteArray, String> {
        val key = store().getOrCreate()
        val db = QayyidDatabaseFactory.openEncrypted(ctx, name, key)
        val repo = LedgerRepository(db)
        repo.setupBusiness("Shop", "YE", listOf("YER"))
        val p = (repo.addParty("Ali", "777", true, false) as Result.Ok).value
        repo.recordDebt(p, Side.RECEIVABLE, "YER", Minor(12_345), "2026-01-01")
        val out = ByteArrayOutputStream()
        BackupService(db).export(out, "pw-1".toCharArray(), ByteArray(32) { 5 }, "test", iterations = 1000, mode = app.qayyid.backup.BackupMode.BUSINESS)
        db.close()
        return out.toByteArray() to p
    }

    @Test fun deletedKeystoreAliasIsClassifiedUnreadableAndNothingIsCreated() {
        makeDataAndBackup()
        val blob = File(keyDir, "db_key.bin").readBytes()
        deleteAlias()
        assertEquals(DbKeyProblem.UNREADABLE, classifyOpen())
        assertArrayEquals(blob, File(keyDir, "db_key.bin").readBytes()) // the key file is untouched
        assertTrue(ctx.getDatabasePath(name).exists())
    }

    @Test fun deletedKeyFileWithDatabasePresentIsMissingAndNoNewKeyIsMade() {
        makeDataAndBackup()
        File(keyDir, "db_key.bin").delete()
        assertEquals(DbKeyProblem.MISSING, classifyOpen())
        assertFalse(File(keyDir, "db_key.bin").exists())
    }

    @Test fun truncatedKeyFileIsUnreadable() {
        makeDataAndBackup()
        File(keyDir, "db_key.bin").writeBytes(ByteArray(5))
        assertEquals(DbKeyProblem.UNREADABLE, classifyOpen())
    }

    @Test fun recoveryRestoreSwapsInNewKeyAndData() {
        val (file, p) = makeDataAndBackup()
        val oldBlob = File(keyDir, "db_key.bin").readBytes()
        deleteAlias()
        assertEquals(DbKeyProblem.UNREADABLE, classifyOpen())

        val k2 = store().stageNew() // new wrap key is created here; db_key.bin untouched
        assertArrayEquals(oldBlob, File(keyDir, "db_key.bin").readBytes())
        val st = QayyidDatabaseFactory.openEncryptedStaging(ctx, staged, k2)
        val summary = BackupService.restoreInto(st, file, Secret.Password("pw-1".toCharArray()), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(1L, summary.counts["ledger_entry"])
        st.close()
        DatabaseSwap.swap(dbDir, name, staged, companion = companion(), keyStagedHere = true) // this restore staged its own key

        val key = store().getOrCreate()
        assertArrayEquals(k2, key)
        val db = QayyidDatabaseFactory.openEncrypted(ctx, name, key)
        assertEquals(12_345L, LedgerRepository(db).balance(p, Side.RECEIVABLE, "YER"))
        assertTrue(LedgerRepository(db).verifyAll().isEmpty()) // audit chain still verifies
        db.close()
        DatabaseSwap.finish(dbDir, companion())
        // the old files are kept for the grace period, not deleted
        assertTrue(File(dbDir, "previous-$name").exists()); assertArrayEquals(oldBlob, File(keyDir, "previous-db_key.bin").readBytes())
        assertFalse(File(keyDir, "db_key.new").exists())
    }

    @Test fun interruptedRecoveryRestoreIsRolledBackForDatabaseAndKey() {
        val (file, _) = makeDataAndBackup()
        val oldBlob = File(keyDir, "db_key.bin").readBytes()
        val oldDb = ctx.getDatabasePath(name).readBytes()
        deleteAlias()
        val k2 = store().stageNew()
        val st = QayyidDatabaseFactory.openEncryptedStaging(ctx, staged, k2)
        BackupService.restoreInto(st, file, Secret.Password("pw-1".toCharArray()), expectMode = app.qayyid.backup.BackupMode.BUSINESS); st.close()
        DatabaseSwap.swap(dbDir, name, staged, companion = companion(), keyStagedHere = true) // finish() never runs: the app "died"
        assertTrue(DatabaseSwap.recover(dbDir, name, staged, companion = companion()))
        assertArrayEquals(oldBlob, File(keyDir, "db_key.bin").readBytes())
        assertArrayEquals(oldDb, ctx.getDatabasePath(name).readBytes())
        assertFalse(File(keyDir, "db_key.new").exists())
    }

    @Test fun startOverKeepsOldFilesAndGivesAnEmptyBookWithANewKey() {
        makeDataAndBackup()
        val oldBlob = File(keyDir, "db_key.bin").readBytes()
        deleteAlias()
        val prefix = DatabaseSwap.setAside(dbDir, name, File(keyDir, "db_key.bin"))
        assertTrue(File(dbDir, prefix + name).exists()); assertArrayEquals(oldBlob, File(keyDir, prefix + "db_key.bin").readBytes())
        val key = store().getOrCreate() // now allowed: no database file
        val db = QayyidDatabaseFactory.openEncrypted(ctx, name, key)
        assertTrue(LedgerRepository(db).verifyAll().isEmpty()); db.close()
        keyDir.listFiles { f -> f.name.startsWith("unreadable-") }?.forEach { it.delete() }
        dbDir.listFiles { f -> f.name.startsWith("unreadable-") }?.forEach { it.delete() }
    }
}
