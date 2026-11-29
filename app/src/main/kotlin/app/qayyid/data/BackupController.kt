package app.qayyid.data

import android.content.Context
import app.qayyid.QayyidApp
import app.qayyid.backup.Qyb
import app.qayyid.backup.RecoveryKey
import app.qayyid.backup.Secret
import app.qayyid.database.BackupService
import app.qayyid.database.DatabaseKeyStore
import app.qayyid.database.DatabaseSwap
import app.qayyid.database.LedgerRepository
import app.qayyid.database.QayyidDatabaseFactory
import app.qayyid.database.RestoreSummary
import java.io.ByteArrayInputStream
import java.io.File
import java.io.OutputStream

/** Blocking backup and restore steps for the screens. Call from Dispatchers.IO. */
class BackupController(private val app: QayyidApp) {
    private val prefs = app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE)

    val lastBackupAt: Long get() = prefs.getLong("last_backup_at", 0L)

    /** Writes the backup, then reads it back and decrypts every chunk to prove the file is good. */
    fun export(open: () -> OutputStream, password: CharArray, recoveryKey: ByteArray, readBack: () -> ByteArray?, iterations: Int = Qyb.DEFAULT_ITERATIONS): Pair<RestoreSummary, Boolean> {
        val out = open()
        val summary = out.use { BackupService(app.db()).export(it, password, recoveryKey, appVersion(), iterations = iterations) }
        val bytes = readBack()
        val verified = bytes != null && try {
            Qyb.decrypt(ByteArrayInputStream(bytes), Secret.Password(password.copyOf())).use { it.readBytes() }; true
        } catch (e: Exception) { false }
        if (verified) prefs.edit().putLong("last_backup_at", System.currentTimeMillis()).apply()
        return summary to verified
    }

    fun newRecoveryKey(): ByteArray = RecoveryKey.generate()

    /** Loads and fully checks the backup in a staging database. Throws on any problem; nothing else is touched. */
    fun stage(bytes: ByteArray, secret: Secret): RestoreSummary {
        app.deleteDatabase(QayyidApp.STAGING_NAME)
        val key = DatabaseKeyStore(app).getOrCreate() // this phone's own key, never one from the backup
        val staging = QayyidDatabaseFactory.openEncryptedStaging(app, QayyidApp.STAGING_NAME, key)
        try {
            return BackupService.restoreInto(staging, bytes, secret)
        } catch (e: Throwable) {
            staging.close(); app.deleteDatabase(QayyidApp.STAGING_NAME); throw e
        } finally { staging.close() }
    }

    /**
     * Replaces the current data with the staged copy. Puts the old data back if the new file will not open.
     * [backupCreatedAt] is the backup's own timestamp, recorded in the new database so its audit trail says the
     * data came from a restore and which backup it was.
     */
    fun commit(backupCreatedAt: Long = 0L) {
        app.closeForSwap()
        val dir: File = app.getDatabasePath(QayyidApp.DB_NAME).parentFile!!
        DatabaseSwap.swap(dir, QayyidApp.DB_NAME, QayyidApp.STAGING_NAME)
        try {
            app.store().snapshot()
        } catch (e: Throwable) {
            app.closeForSwap(); DatabaseSwap.rollback(dir, QayyidApp.DB_NAME); throw e
        }
        DatabaseSwap.finish(dir) // finished restore: the next start must not roll it back
        // The restored data is in place and opens. Note the restore in its audit chain; a failure here is reported
        // by nothing else, but it must never turn a good restore into a rollback, so it does not throw.
        runCatching { LedgerRepository(app.db()).recordRestore(backupCreatedAt) }
        // The replaced files stay as previous-* until the grace period ends, so a restore done by mistake can be
        // undone from the files on disk (BACKUP_AND_RESTORE_DESIGN section 6).
        DatabaseSwap.expirePrevious(dir, QayyidApp.DB_NAME)
    }

    fun discardStaged() { app.deleteDatabase(QayyidApp.STAGING_NAME) }

    private fun appVersion() = try { app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "?" } catch (e: Exception) { "?" }
}
