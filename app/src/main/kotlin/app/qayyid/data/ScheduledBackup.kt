package app.qayyid.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import app.qayyid.QayyidApp
import app.qayyid.backup.AutoBackup
import app.qayyid.backup.Qyb
import app.qayyid.backup.Secret
import app.qayyid.backup.WrongSecretException
import java.io.File
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The nightly automatic backup. One inexact alarm a day (the reminders pattern: no exact-alarm permission, a few
 * minutes of drift is fine), one run that builds and checks the backup in memory before any destination is touched,
 * then writes it to the SAF folder the user picked once, or to app-private storage when there is no folder or the
 * folder cannot be written. The destination keeps the newest [AutoBackup.KEEP] of our own files; anything else in
 * the folder is never touched.
 *
 * Unattended by design (owner's answer): the secret is the scheduled-backup recovery key,
 * stored wrapped by an Android Keystore key; a run never asks for a password. A run that fails records its failure
 * in prefs instead of throwing, so the alarm chain stays alive and the settings screen can show what happened.
 */
object ScheduledBackup {
    const val FIRE_TIME_LOCAL = "03:00" // my choice: the small hours, when the phone is likely idle; inexact anyway
    const val STATUS_OK_TREE = "ok_tree"
    const val STATUS_OK_APP = "ok_app"
    const val STATUS_FAILED = "failed"

    /** The modes that exist and have scheduled backup on. A mode with no database is never listed and never created by a run. */
    fun modesOn(app: QayyidApp): List<Mode> = Mode.values().filter { app.modeExists(it) && app.prefsOf(it).autoBackupOn }

    private fun anyOn(app: QayyidApp) = modesOn(app).isNotEmpty()

    /** Sets the next nightly alarm, or cancels it when the feature is off. */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(ctx, 3, Intent(ctx, ScheduledBackupReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        am.cancel(pi)
        if (anyOn(ctx.applicationContext as QayyidApp))
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, LocalClock.nextFireAt(LocalTime.parse(FIRE_TIME_LOCAL)), pi)
    }

    /**
     * One run. Blocking. Never throws: the outcome lands in prefs (autoBackupLastStatus, and on success
     * autoBackupLastAt plus the shared last-backup moment the backup screen shows).
     */
    fun runNow(ctx: Context) {
        val app = ctx.applicationContext as QayyidApp
        // One alarm, each mode on its own setting, folder, key, status and file names. One mode failing never stops the other.
        for (m in modesOn(app)) runMode(ctx, m)
    }

    /** One mode's run. Never creates the mode, never reads or writes the other mode's settings. */
    fun runMode(ctx: Context, mode: Mode) {
        val app = ctx.applicationContext as QayyidApp
        val prefs = app.prefsOf(mode)
        if (!app.modeExists(mode) || !prefs.autoBackupOn) return
        val ctl = BackupController(app, mode)
        try {
            val build = ctl.buildScheduled()
            val built = build.bytes
            val name = AutoBackup.fileName(LocalClock.today().toString(), mode.backup)
            val tree = prefs.autoBackupTree?.let(Uri::parse)
            val now = System.currentTimeMillis()
            val treeName = if (tree != null) writeToTree(ctx, ctl, tree, name, built) else null
            val treeOk = treeName != null
            if (treeName != null) rotateTree(ctx, tree!!, treeName, mode)
            val appOk = if (treeOk) false else writeToAppStorage(ctx, ctl, name, built, mode)
            if (appOk) rotateAppStorage(ctx, name, mode)
            // The marker rule is pure (AutoBackup.afterRun): a fallback copy never clears a shared-folder failure;
            // only a successful shared write does.
            val out = AutoBackup.afterRun(treeConfigured = tree != null, treeWrote = treeOk, appWrote = appOk,
                sharedFailedAt = prefs.autoBackupSharedFailedAt, now = now)
            prefs.autoBackupSharedFailedAt = out.sharedFailedAt
            prefs.autoBackupLastStatus = statusOf(out.destination)
            // The nightly copy carries the ledger and the cashbook even when the budgets file will not open, and this is the run's own
            // record of which part it left out. Zeroed by a run that carried the budgets, so it describes the LAST run and not history.
            prefs.autoBackupBudgetsOmittedAt = if (build.budgetsOmitted) now else 0L
            if (out.destination == AutoBackup.Destination.NONE) return
            prefs.autoBackupLastAt = now
            ctl.markBackedUp(now)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Exception, not Throwable (OnMain.kt:39-40 sets the same rule): an Error is not turned into a status line, and the catch body
            // itself concatenates and writes, which could throw again and abort the loop and cost the other mode its run.
            prefs.autoBackupLastStatus = STATUS_FAILED
            prefs.recordStartupFailure(WriteFailure.startupLine("scheduled backup " + mode.key + " failed", e))
        }
    }

    /**
     * The status one run leaves behind for the settings screen to read. Pure, so the case that matters most (the shared
     * folder failed and the only copy is inside the app) is asserted by a test rather than reasoned about.
     */
    fun statusOf(destination: AutoBackup.Destination): String = when (destination) {
        AutoBackup.Destination.TREE -> STATUS_OK_TREE
        AutoBackup.Destination.APP -> STATUS_OK_APP
        AutoBackup.Destination.NONE -> STATUS_FAILED
    }

    /**
     * One fire, in the order that keeps the chain alive: the next night is armed first, then the run happens. The run
     * is what the system may kill, so nothing the run does can be allowed to decide whether tomorrow has an alarm; an
     * arm that fails still lets tonight's run happen. Pure and separate so the order is asserted by a test rather than
     * read out of a receiver.
     */
    fun fire(armNext: () -> Unit, run: () -> Unit) {
        runCatching { armNext() }
        run()
    }

    /** After a reboot or an update: one catch-up run when the phone was off past the fire time and no run happened today. */
    fun catchUp(ctx: Context) {
        val app = ctx.applicationContext as QayyidApp
        val now = LocalDateTime.now(LocalClock.zone)
        if (now.toLocalTime().isBefore(LocalTime.parse(FIRE_TIME_LOCAL))) return
        for (m in modesOn(app)) {
            val last = app.prefsOf(m).autoBackupLastAt
            if (last != 0L && !Instant.ofEpochMilli(last).atZone(LocalClock.zone).toLocalDate().isBefore(now.toLocalDate())) continue // this mode already ran today
            runMode(ctx, m)
        }
    }

    /** Remembers the folder the user picked, with a persisted permission so later runs can write without asking. */
    fun persistTree(ctx: Context, mode: Mode, tree: Uri) {
        ctx.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        (ctx.applicationContext as QayyidApp).prefsOf(mode).autoBackupTree = tree.toString()
    }

    /**
     * Writes into the picked folder and only reports success when the bytes read back equal what we built. The
     * document is created under the temporary name ([AutoBackup.partOf]), never under the final one: the final name is
     * the claim that the bytes are complete, so it is given only after the read-back matched, by a rename. A run the
     * system kills mid-write therefore leaves a file [AutoBackup.isOurs] refuses, which no count and no rotation sees.
     * On any failure (or a read-back mismatch, or a rename that did not happen) the document is deleted again, and a
     * delete that itself fails is retried once. A folder we cannot write leaves nothing behind.
     */
    private fun writeToTree(ctx: Context, ctl: BackupController, tree: Uri, name: String, built: ByteArray): String? {
        val part = AutoBackup.partOf(name)
        val doc = runCatching {
            DocumentsContract.createDocument(ctx.contentResolver,
                DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)),
                "application/octet-stream", part)
        }.getOrNull() ?: return null
        val ok = runCatching {
            ctl.writeChecked(built,
                { ctx.contentResolver.openOutputStream(doc, "w")!! },
                { ctx.contentResolver.openInputStream(doc)?.use { it.readBytes() } })
        }.getOrDefault(false)
        if (!ok) {
            runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, doc) }
                .recoverCatching { DocumentsContract.deleteDocument(ctx.contentResolver, doc) }
            return null
        }
        // Read back equal: the file may carry the final name now. A rename that does not happen is a failed run, not
        // a finished one, so the part file goes and the night counts as a failure. A provider may answer the rename
        // with null instead of throwing, and runCatching turns that into the same null: both are the failure path
        // below, never a silent success with a .part file left behind. READ: the code path here. EXPECTATION, not read
        // from this tree: that renameDocument returns null on a refused rename; which storage providers actually do it
        // cannot be shown by any file in this repository.
        val renamed = runCatching { DocumentsContract.renameDocument(ctx.contentResolver, doc, name) }.getOrNull()
        if (renamed == null) {
            runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, doc) }
                .recoverCatching { DocumentsContract.deleteDocument(ctx.contentResolver, doc) }
            return null
        }
        // The name the file actually got: a provider that renames onto a name already taken answers with "... (1).qyb", and
        // rotation must protect that file, not the name that was asked for.
        return runCatching {
            ctx.contentResolver.query(renamed, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: name
    }

    /**
     * App-private fallback, same rule as the folder: the bytes are written and read back under the temporary name, and
     * only a file that read back clean is renamed to its final name. A file that did not read back clean is deleted,
     * never left as a backup, and a rename that fails is a failed run.
     */
    private fun writeToAppStorage(ctx: Context, ctl: BackupController, name: String, built: ByteArray, mode: Mode): Boolean {
        val dir = runCatching { appStorageDir(ctx).apply { mkdirs() } }.getOrNull() ?: return false
        val f = File(dir, AutoBackup.partOf(name))
        val ok = runCatching {
            ctl.writeChecked(built, { java.io.FileOutputStream(f) as OutputStream }, { f.readBytes() })
        }.getOrDefault(false)
        if (!ok) { runCatching { f.delete() }; return false }
        if (!runCatching { f.renameTo(File(dir, name)) }.getOrDefault(false)) { runCatching { f.delete() }; return false }
        return true
    }

    /** Our own automatic backups in the picked folder (id = document id), newest first. Never any foreign file. */
    private fun listOurs(ctx: Context, tree: Uri, mode: Mode): List<AutoBackup.Entry<String>> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val entries = ArrayList<AutoBackup.Entry<String>>()
        ctx.contentResolver.query(children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_LAST_MODIFIED),
            null, null, null)?.use { c ->
            while (c.moveToNext()) entries += AutoBackup.Entry(c.getString(0), c.getString(1) ?: "", if (c.isNull(2)) 0L else c.getLong(2))
        }
        return AutoBackup.newestFirst(entries, mode.backup)
    }

    /** The enable-flow branch point: true when the picked folder already holds at least one of our automatic backups. */
    fun folderHasOurBackups(ctx: Context, tree: Uri, mode: Mode): Boolean = runCatching { listOurs(ctx, tree, mode).isNotEmpty() }.getOrDefault(false)

    /**
     * Option-1 enable check (the peer's data-loss closing, flagged for the owner): when the picked folder already
     * holds our automatic backups, enabling requires the recovery key those files were written under. The typed key
     * is tried IN MEMORY against our newest files - nothing is written, nothing is generated. Qyb.decrypt resolves
     * the key wrap before reading any chunk, so a wrong key fails fast as WrongSecretException; a corrupt or
     * unreadable file is skipped and the next one tried.
     */
    fun checkRecoveryKeyForFolder(ctx: Context, tree: Uri, mode: Mode, typedKey: String): AutoBackup.KeyCheck {
        val files = runCatching { listOurs(ctx, tree, mode) }.getOrDefault(emptyList()).take(3)
        var opened = 0
        var wrongKey = 0
        for (f in files) {
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, f.id)
            val attempt = runCatching {
                val inp = ctx.contentResolver.openInputStream(uri) ?: throw java.io.IOException("cannot open")
                inp.use { Qyb.decrypt(it, Secret.Recovery(typedKey)).read() }
            }
            when {
                attempt.isSuccess -> opened++
                // A readable file that refused the key: the verdict can be MISMATCH. Anything else (corrupt
                // header, truncated chunk, unreadable document) judged nothing and is skipped; only when every
                // tried file is one does the screen hear UNREADABLE instead of "wrong key".
                attempt.exceptionOrNull() is WrongSecretException -> wrongKey++
            }
        }
        return AutoBackup.keyCheck(files.size, opened, wrongKey)
    }

    private fun rotateTree(ctx: Context, tree: Uri, justWritten: String, mode: Mode) = runCatching {
        for (id in AutoBackup.toDelete(listOurs(ctx, tree, mode), mode.backup, justWritten = justWritten))
            runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, id)) }
    }

    private fun rotateAppStorage(ctx: Context, justWritten: String, mode: Mode) = runCatching {
        val files = (appStorageDir(ctx).listFiles() ?: emptyArray()).map { AutoBackup.Entry(it, it.name, it.lastModified()) }
        for (f in AutoBackup.toDelete(files, mode.backup, justWritten = justWritten)) runCatching { f.delete() }
    }

    private fun appStorageDir(ctx: Context) = File(ctx.filesDir, "scheduled-backups")
}

class ScheduledBackupReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent?) {
        val pending = goAsync()
        // The next night is armed BEFORE the run starts, on the main thread, and the run cannot skip it: a run the
        // system kills (the receiver gets about ten seconds of goAsync) used to leave no alarm at all, because the
        // only arm sat in the finally block below, and the chain stopped for good while the screen still showed the
        // last successful backup.
        ScheduledBackup.fire(
            armNext = { ScheduledBackup.schedule(ctx) },
            run = {
                Thread {
                    try { ScheduledBackup.runNow(ctx) } catch (_: Exception) { } finally { pending.finish() }
                }.start()
            },
        )
    }
}
