package app.qayyid.data

import android.content.Context
import app.qayyid.QayyidApp
import app.qayyid.backup.MiniJson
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

    /**
     * Builds the backup in memory and checks it (every chunk decrypts, the manifest counts match the summary) BEFORE the destination is
     * opened, so a bad backup never touches an existing file. Then writes it and reads the destination back: it must equal what was built.
     */
    fun export(open: () -> OutputStream, password: CharArray, recoveryKey: ByteArray, readBack: () -> ByteArray?, iterations: Int = Qyb.DEFAULT_ITERATIONS): Pair<RestoreSummary, Boolean> {
        val buf = java.io.ByteArrayOutputStream()
        val summary = BackupService(app.db()).export(buf, password, recoveryKey, appVersion(), iterations = iterations)
        val built = buf.toByteArray()
        if (!checkContent(built, password, summary)) return summary to false
        open().use { it.write(built) }
        val back = readBack()
        val verified = back != null && back.contentEquals(built)
        if (verified) prefs.edit().putLong("last_backup_at", System.currentTimeMillis()).apply()
        return summary to verified
    }

    /** Decrypts the whole file and compares the manifest with the summary, row type by row type. */
    internal fun checkContent(bytes: ByteArray, password: CharArray, summary: RestoreSummary): Boolean = try {
        val counts = HashMap<String, Long>()
        var manifest: Map<String, Any?>? = null
        Qyb.decrypt(ByteArrayInputStream(bytes), Secret.Password(password.copyOf())).bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (l in lines) {
                if (l.isEmpty()) continue
                val o = MiniJson.parseObject(l)
                if (o["t"] == "manifest") { @Suppress("UNCHECKED_CAST") manifest = o["r"] as Map<String, Any?> }
                else counts.merge(o["t"] as String, 1L, Long::plus)
            }
        }
        @Suppress("UNCHECKED_CAST") val mc = (manifest?.get("counts") as? Map<String, Any?>)?.mapValues { it.value as Long }
        mc != null && summary.counts.all { (k, v) -> (counts[k] ?: 0L) == v && (mc[k] ?: 0L) == v } && counts.keys.all { it in summary.counts }
    } catch (e: Exception) { false }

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
        runCatching { (app as QayyidApp).prefs.clearReminderStates() } // reminder state belonged to the old data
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
