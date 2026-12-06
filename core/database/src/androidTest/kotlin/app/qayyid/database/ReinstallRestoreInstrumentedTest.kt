package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.backup.RecoveryKey
import app.qayyid.backup.Secret
import app.qayyid.backup.WrongSecretException
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore

/**
 * A reinstall, on a device: everything the app kept on the phone is gone (the database, the wrapped key file, and the
 * Keystore key that wraps it), and the only two things left are the scheduled backup file and the recovery key the
 * merchant wrote down.
 *
 * This is not the lost-key case: there the app still has its own key file and can stage a new one. Here nothing of the
 * old install survives, so the file has to open with the written key alone, on a fresh install with a brand new device
 * key. The test also holds the failure a merchant is most likely to meet: a mistyped key opens nothing and changes nothing.
 */
@RunWith(AndroidJUnit4::class)
class ReinstallRestoreInstrumentedTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val alias = "qayyid_test_wrap_reinstall"
    private val name = "ri-active.db"
    private val staged = "ri-staged.db"

    private val dbDir get() = ctx.getDatabasePath(name).parentFile!!
    private val keyDir get() = ctx.noBackupFilesDir
    private fun store() = DatabaseKeyStore(ctx, alias, name, DatabaseKeyStore.BUSINESS_KEY_FILE)
    private fun companion() = DatabaseSwap.Companion(File(keyDir, "db_key.bin"), File(keyDir, "db_key.new"), File(keyDir, "previous-db_key.bin"))

    /** Everything an install leaves behind: the book, the wrapped key, the staged and previous files, and the wrap key. */
    private fun wipe() {
        listOf(name, staged, "previous-$name", "older-previous-$name").forEach { ctx.deleteDatabase(it) }
        keyDir.listFiles { f -> f.name.startsWith("db_key") || f.name.contains("-db_key") }?.forEach { it.delete() }
        dbDir.listFiles { f -> f.name == "swap.pending" || f.name.startsWith("previous-$name") }?.forEach { it.delete() }
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.let { if (it.containsAlias(alias)) it.deleteEntry(alias) }
    }

    @Before fun before() = wipe()
    @After fun after() = wipe()

    /** A book with one debt, and the scheduled backup file plus the recovery key the merchant wrote down. */
    private fun bookAndScheduledFile(): Triple<ByteArray, String, String> {
        val key = store().getOrCreate()
        val db = QayyidDatabaseFactory.openEncrypted(ctx, name, key)
        val repo = LedgerRepository(db)
        repo.setupBusiness("Shop", "YE", listOf("YER"))
        val party = (repo.addParty("Ali", "777", true, false) as Result.Ok).value
        repo.recordDebt(party, Side.RECEIVABLE, "YER", Minor(12_345), "2026-01-01")
        val written = RecoveryKey.generate()
        val out = ByteArrayOutputStream()
        // No password: this is the unattended file the nightly run writes, opened by the recovery key alone.
        BackupService(db).export(out, password = null, recoveryKey = written, appVersion = "test", iterations = 1000, mode = app.qayyid.backup.BackupMode.BUSINESS)
        db.close()
        return Triple(out.toByteArray(), RecoveryKey.format(written), party)
    }

    @Test fun aReinstalledPhoneRestoresFromTheWrittenKeyAlone() {
        val (file, writtenText, party) = bookAndScheduledFile()

        wipe() // the reinstall: the book, the wrapped key and the Keystore key are all gone
        assertFalse("the book file survived the wipe", ctx.getDatabasePath(name).exists())
        assertFalse("the wrapped key survived the wipe", File(keyDir, "db_key.bin").exists())
        assertFalse("the wrap key survived the wipe",
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.containsAlias(alias))

        val freshKey = store().getOrCreate() // a fresh install makes a new device key, unrelated to the old one
        val st = QayyidDatabaseFactory.openEncryptedStaging(ctx, staged, freshKey)
        val summary = BackupService.restoreInto(st, file, Secret.Recovery(writtenText), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(1L, summary.counts["ledger_entry"])
        assertEquals(1L, summary.counts["party"])
        st.close()
        DatabaseSwap.swap(dbDir, name, staged, companion = companion(), keyStagedHere = false)

        val db = QayyidDatabaseFactory.openEncrypted(ctx, name, freshKey)
        try {
            assertEquals(12_345L, LedgerRepository(db).balance(party, Side.RECEIVABLE, "YER"))
            assertTrue("the audit chain must still verify after a restore onto a new install", LedgerRepository(db).verifyAll().isEmpty())
        } finally { db.close() }
        DatabaseSwap.finish(dbDir, companion())
    }

    @Test fun aMistypedKeyOpensNothingAndChangesNothing() {
        val (file, _, _) = bookAndScheduledFile()
        wipe()
        val freshKey = store().getOrCreate()
        val st = QayyidDatabaseFactory.openEncryptedStaging(ctx, staged, freshKey)
        val wrong = RecoveryKey.format(RecoveryKey.generate())
        try {
            BackupService.restoreInto(st, file, Secret.Recovery(wrong), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
            fail("a wrong recovery key opened the file")
        } catch (_: WrongSecretException) { /* the expected answer */ } finally { st.close() }
        // Nothing was installed: the phone still has no book, so the merchant can try again with the right key.
        assertFalse("a refused restore must not install anything", ctx.getDatabasePath(name).exists())
    }
}
