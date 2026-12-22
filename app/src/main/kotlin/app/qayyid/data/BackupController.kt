package app.qayyid.data

import android.content.Context
import app.qayyid.QayyidApp
import app.qayyid.backup.BackupCheck
import app.qayyid.backup.DiskFull
import app.qayyid.backup.DiskFullException
import app.qayyid.backup.Qyb
import app.qayyid.backup.RecoveryKey
import app.qayyid.backup.Secret
import app.qayyid.database.AndroidKeyWrapper
import app.qayyid.database.BackupService
import app.qayyid.database.DbKeyProblem
import app.qayyid.database.DatabaseKeyStore
import app.qayyid.database.ExtraRecord
import app.qayyid.database.DatabaseSwap
import app.qayyid.database.LedgerRepository
import app.qayyid.database.QayyidDatabaseFactory
import app.qayyid.database.RestoreFailedException
import app.qayyid.database.RestoreStamp
import app.qayyid.database.RestoreSummary
import app.qayyid.database.WrongModeException
import java.io.File
import java.io.OutputStream

/** The scheduled backup cannot run: its stored recovery key is missing or the Keystore wrap no longer opens. Never silently replaced. */
class ScheduledBackupKeyException : Exception("scheduled backup key is missing or unreadable")

/** Blocking backup and restore steps for the screens. Call from Dispatchers.IO. */
class BackupController(private val app: QayyidApp, private val mode: Mode) {

    companion object {
        /**
         * What a restore does to the budget file, decided in one place so a case can hold it without a device.
         *
         * The record the backup carried, read into budgets - or null, which means the file carried none and the old file
         * is cleared: a budget is a lens over one book's rows, so one left behind would measure a book that is gone. A
         * record that cannot be read is refused by [BudgetStore.fromMap] rather than read as an empty book, because an
         * empty book looks exactly like a merchant who had no budgets.
         */
        fun budgetsForRestore(summary: RestoreSummary): List<app.qayyid.domain.Budgets.Budget>? =
            summary.budgets?.let { BudgetStore.fromMap(it) }
    }
    // [mode] has no default: every caller names it, so a background run can never silently use the active mode. It is captured when the controller is made: a restore started in one mode finishes in that mode even if the active mode changes meanwhile.
    private val prefs = app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE)

    /**
     * What stage() hands to commit(): the summary and whether THIS restore staged a key. It is RETURNED rather than kept on the instance: the
     * screen holds the controller in remember(ctlMode), so a recomposition can hand the confirm step a different instance for the same mode, and a
     * field would then read false for a restore that did stage one. Every other thing commit() needs (mode, prefs, the hand-off) is derived from
     * (app, mode) and is identical across instances, so this is the only value that had to travel.
     */
    data class StagedRestore(val summary: RestoreSummary, val keyStagedHere: Boolean)

    /** A pref of this controller's mode. Business keeps its old names; personal is prefixed, so one mode's backup, restore or cashbook hand-over never reads or clears the other's. */
    private fun pk(name: String) = mode.prefPrefix + name

    val lastBackupAt: Long get() = prefs.getLong(pk("last_backup_at"), 0L)

    /**
     * What a finished backup is: the summary the file's manifest describes, whether the destination read back equal, and whether the budgets
     * were left out because their file would not open. The last field is not decoration: a backup missing a part must say which part, and
     * [summary] alone cannot tell "this book has no budgets" from "this book's budgets would not open".
     */
    data class BackupResult(val summary: RestoreSummary, val verified: Boolean, val budgetsOmitted: Boolean = false)

    /** A scheduled backup built in memory: the bytes, their summary, and whether the budgets were left out. */
    data class ScheduledBuild(val bytes: ByteArray, val summary: RestoreSummary, val budgetsOmitted: Boolean = false)

    /**
     * The budgets as a backup record, plus whether they were left out because their file will not open. A file that is there and unreadable no
     * longer fails the backup: one unreadable plan file used to mean no backup at all, of the ledger or the cashbook either (main, 22 Dec 2026).
     * The caller carries what it can and says in the result which part it left behind.
     */
    private fun budgetsRecord(): Pair<List<ExtraRecord>, Boolean> {
        val book = BudgetBook.of(app, mode)
        val store = book.budgetStore()
        if (store.unreadable()) return emptyList<ExtraRecord>() to true
        val record = store.backupRecord() ?: return emptyList<ExtraRecord>() to false
        return listOf(ExtraRecord(BackupService.BUDGETS, record)) to false
    }

    /** True when this book's budgets file is there and cannot be decoded: the screens say so before the backup, not only in its result. */
    fun budgetsUnreadable(): Boolean = BudgetBook.of(app, mode).budgetStore().unreadable()

    /**
     * Builds the backup in memory and checks it (every chunk decrypts under the password and under the recovery key, the manifest counts match the summary) BEFORE the destination is
     * opened, so a bad backup never touches an existing file. Then writes it and reads the destination back: it must equal what was built.
     */
    fun export(open: () -> OutputStream, password: CharArray, recoveryKey: ByteArray, readBack: () -> ByteArray?, iterations: Int = Qyb.DEFAULT_ITERATIONS,
               previous: () -> ByteArray? = { null }, restore: (ByteArray) -> Unit = {}, discard: () -> Unit = {}, onUndoFailed: () -> Unit = {}): BackupResult {
        val buf = java.io.ByteArrayOutputStream()
        // The cashbook goes into the backup too. If it exists but cannot be read, the backup fails (CashbookUnreadableException) instead of leaving it out.
        val budgets = budgetsRecord()
        val cash = (app.cashbookOf(mode).backupRecord()?.let { listOf(ExtraRecord(BackupService.CASHBOOK, it)) } ?: emptyList()) + budgets.first
        val summary = BackupService(app.db(mode), clock = { app.store(mode).now() }).export(buf, password, recoveryKey, appVersion(), iterations = iterations, extras = cash, mode = mode.backup)
        val built = buf.toByteArray()
        if (!checkContent(built, password, recoveryKey, summary)) throw IllegalStateException("backup verification failed")
        // Written through the guard: a write that fails or does not read back equal puts back what the document held (or deletes
        // a new one), so no truncated file is left under a backup name and a good backup of the same name is not lost.
        val verified = GuardedWrite.write(built, open, readBack, previous, restore, discard, onUndoFailed)
        if (verified) prefs.edit().putLong(pk("last_backup_at"), System.currentTimeMillis()).apply()
        return BackupResult(summary, verified, budgets.second)
    }

    /**
     * Opens the whole file with the password AND with the recovery key (as shown to the user) and compares the manifest with the summary,
     * row type by row type. Both wraps must open and give the same content, so "verified" holds for both ways to restore.
     */
    internal fun checkContent(bytes: ByteArray, password: CharArray?, recoveryKey: ByteArray, summary: RestoreSummary): Boolean =
        BackupCheck.verify(bytes, password, recoveryKey, summary.counts)

    /**
     * Turns the scheduled backup on: generates its recovery key, stores it wrapped by an Android Keystore key in
     * no-backup storage (the db_key.bin pattern), and returns the key in the exact text form the user writes down.
     * The written-down key is the ONLY way to open these backups on another phone; the stored copy serves this
     * phone's unattended runs. Enabling again replaces the key: older automatic backups keep opening with the key
     * that was shown when they were written.
     */
    fun enableScheduledBackup(): String {
        val key = RecoveryKey.generate()
        storeScheduledKey(key)
        return RecoveryKey.format(key)
    }

    /**
     * Enables with an EXISTING recovery key (the picked folder already held our automatic backups and the typed key
     * opened one of them): stores THAT key under a fresh Keystore wrap. No new key is generated, so every file
     * already in the folder keeps opening with the key the merchant already wrote down. False when the text is not
     * a well-formed recovery key; nothing is stored then.
     */
    fun enableScheduledBackupWith(typedKey: String): Boolean {
        val key = RecoveryKey.parse(typedKey) ?: return false
        storeScheduledKey(key)
        return true
    }

    /** The scheduled-backup recovery key, or null when there is none or the Keystore wrap no longer opens (never silently replaced). */
    fun scheduledBackupKey(): ByteArray? {
        if (!scheduledKeyFile.exists()) return null
        return runCatching { scheduledWrapper.unwrap(scheduledKeyFile.readBytes()) }.getOrNull()
    }

    /** Forgets the scheduled-backup key. Backups already written still open with the key the user wrote down. */
    fun disableScheduledBackup() { scheduledKeyFile.delete() }

    /**
     * Builds a scheduled backup in memory and checks it (the recovery wrap opens and the manifest counts match)
     * BEFORE any destination is touched, the same discipline as the manual export. Throws [ScheduledBackupKeyException]
     * when there is no usable key; nothing is written anywhere in that case.
     */
    fun buildScheduled(): ScheduledBuild {
        val key = scheduledBackupKey() ?: throw ScheduledBackupKeyException()
        val buf = java.io.ByteArrayOutputStream()
        val budgets = budgetsRecord()
        val cash = (app.cashbookOf(mode).backupRecord()?.let { listOf(ExtraRecord(BackupService.CASHBOOK, it)) } ?: emptyList()) + budgets.first
        val summary = BackupService(app.db(mode), clock = { app.store(mode).now() }).export(buf, null, key, appVersion(), extras = cash, mode = mode.backup)
        val built = buf.toByteArray()
        if (!checkContent(built, null, key, summary)) throw IllegalStateException("backup verification failed")
        return ScheduledBuild(built, summary, budgets.second)
    }

    /** Writes an already-built backup and reads the destination back; true when it holds exactly what was built. */
    fun writeChecked(built: ByteArray, open: () -> OutputStream, readBack: () -> ByteArray?): Boolean {
        open().use { it.write(built) }
        return readBack()?.contentEquals(built) == true
    }

    /** Marks the shared "last backup" moment the manual screen shows; a scheduled backup is a backup. */
    fun markBackedUp(at: Long) { prefs.edit().putLong(pk("last_backup_at"), at).apply() }

    private fun storeScheduledKey(key: ByteArray) {
        val tmp = File(scheduledKeyFile.parentFile, scheduledKeyFile.name + ".tmp")
        // Write, flush to disk, then rename: a power cut never leaves a half-written key file (the db_key.bin discipline).
        java.io.FileOutputStream(tmp).use { it.write(scheduledWrapper.wrap(key)); it.fd.sync() }
        check(tmp.renameTo(scheduledKeyFile)) { "could not store the scheduled backup key" }
        try { java.io.FileInputStream(scheduledKeyFile.parentFile).use { it.fd.sync() } } catch (_: Exception) { }
    }

    private val scheduledKeyFile: File get() = File(app.noBackupFilesDir, if (mode == Mode.BUSINESS) "sched_backup_key.bin" else "sched_backup_key." + mode.key + ".bin")
    private val scheduledWrapper get() = AndroidKeyWrapper(if (mode == Mode.BUSINESS) "qayyid_sched_backup_wrap" else "qayyid_sched_backup_wrap_" + mode.key)

    fun newRecoveryKey(): ByteArray = RecoveryKey.generate()

    /**
     * Proves the whole file with NO side effect: the container version and mode, the secret, truncation, the manifest and audit head,
     * every ledger rule, and every cashbook record through the codec. It restores into a scratch database (its own name, a throwaway
     * key, deleted before this returns), so no staged file, key, flag or pending cashbook of either mode is read or changed.
     * Throws [WrongModeException] when the file is for the other mode ONLY if [expectMode] is given; the caller that is allowed to
     * switch (an established install with a good file for the other mode) passes null and reads [RestoreSummary.mode].
     */
    fun validate(bytes: ByteArray, secret: Secret, expectMode: app.qayyid.backup.BackupMode?): RestoreSummary {
        val info = BackupService.peek(bytes)
        if (expectMode != null && info.mode != expectMode) throw WrongModeException(info.mode, expectMode)
        // A scratch name of its own for every call and every mode: the two modes, or two validates running at once, can never open the
        // same file, and a name left behind by a killed run is never opened again. It is opened INSIDE the try, so a failure while
        // opening it is cleaned up like any other.
        val name = "qayyid-validate-" + mode.backup.key + "-" + java.util.UUID.randomUUID().toString().replace("-", "") + ".db"
        val key = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        var scratch: app.qayyid.database.QayyidDatabase? = null
        try {
            scratch = QayyidDatabaseFactory.openEncryptedStaging(app, name, key)
            val summary = BackupService.restoreInto(scratch, bytes, secret, null, expectMode ?: info.mode, bookTag = mode.key)
            summary.cashbook?.let { rec ->
                try { CashbookCodec.fromMap(rec, mode = mode) } catch (e: CashbookCodec.FormatException) { throw RestoreFailedException("cashbook record is not usable", e) }
            }
            return summary
        } catch (e: Throwable) {
            throw if (DiskFull.isDiskFull(e)) DiskFullException(e) else e
        } finally {
            // Close first, then delete: the files of a scratch database can only go once the connection is closed.
            runCatching { scratch?.close() }
            app.deleteDatabase(name)
        }
    }

    /**
     * Loads and fully checks the backup in this mode's staging database. Throws on any problem. A refusal (wrong mode, newer or damaged file,
     * wrong secret, a cashbook record that does not decode) happens BEFORE anything is touched: the other mode is never touched at all, and in
     * this mode no waiting cashbook, flag or staged file is cleared by a file that was refused. A recovery restore (the key of this mode is lost) is
     * locked to this mode, so a personal file can never restore over a business database that lost its key, nor the other way round.
     */
    fun stage(bytes: ByteArray, secret: Secret, recovery: Boolean = false, discardWaiting: Boolean = false): StagedRestore {
        val info = BackupService.peek(bytes)
        if (info.mode != mode.backup) throw WrongModeException(info.mode, mode.backup)
        // An earlier restore's cashbook that is still waiting must not be overwritten or forgotten unasked: refuse before anything is
        // touched. The screen then asks, and calls again with discardWaiting = true once the merchant has agreed.
        if (!discardWaiting) stagedHandoff.refuseIfWaiting()
        validate(bytes, secret, mode.backup)
        app.deleteDatabase(mode.slot.staging)
        // A leftover staged key is NOT deleted here. In the kept state that key is the only key that opens the book already on disk, so deleting it
        // before this restore has succeeded would destroy the only evidence and could leave an unopenable book. Intent is passed to swap() instead:
        // only a restore that staged its own key (the recovery path) may move one, and recover()'s clean-up drops a leftover once the active key is
        // in place.
        // Recovery restore (the key of this phone is lost): a NEW key goes to db_key.new, swapped in with the data. Never a key from the backup.
        // An ordinary restore in the kept state (the database is there, its active key is not) has no key to use. The key path decides that in
        // core, where a JVM test can reach it: ordinaryRestoreKey returns the key or throws KeyProblem carrying the mode. This layer only maps it.
        val key = try {
            if (recovery) DatabaseKeyStore(app, dbName = mode.slot.db, keyFileName = mode.slot.keyFile).stageNew()
            else DatabaseKeyStore(app, dbName = mode.slot.db, keyFileName = mode.slot.keyFile).getOrCreateForRestore(mode.key) // this phone's own key
        } catch (e: app.qayyid.database.KeyProblem) {
            throw QayyidApp.ModeOpenFailedException(mode, e)
        }

        val staging = QayyidDatabaseFactory.openEncryptedStaging(app, mode.slot.staging, key)
        try {
            // The restored shared-box rows are stamped as this device's (see RestoreStamp), so the two phones agree on who wrote them.
            // The shared-box identity is the install's, not a mode's: it stays global (the same phone writes the same device id in either mode).
            val stamp = RestoreStamp(app.prefs.boxDeviceId, app.prefs.boxDeviceName, System.currentTimeMillis())
            val summary = BackupService.restoreInto(staging, bytes, secret, stamp, mode.backup, bookTag = mode.key)
            // The backup opened with the password or key it was given, so this restore will go on: only now is the waiting cashbook
            // let go (a wrong password or a damaged file loses nothing).
            if (discardWaiting) stagedHandoff.discardWaiting()
            // Check the cashbook record now, before anything is replaced; keep it aside until commit. A backup made before the cashbook existed has none.
            // Remember whether THIS restore stages a cashbook. A kept file from an earlier restore has the same name, so the file
            // alone cannot say whose it is; commit applies the staged file only when this flag says it is this restore's own.
            prefs.edit().putBoolean(pk("cashbook_staged_own"), summary.cashbook != null).apply()
            // A budgets record this build cannot read is a refused restore, checked before anything is replaced, the same way the cashbook
            // record is. A record that reads as an empty list is a book with no budgets, which is a different thing and is allowed.
            summary.budgets?.let { rec ->
                try { BudgetStore.fromMap(rec) } catch (e: IllegalArgumentException) { throw RestoreFailedException("budgets record is not usable", e) }
            }
            stagedHandoff.discard()
            summary.cashbook?.let { rec ->
                // A cashbook record this app would not have written is a refused restore, with the reason kept: the merchant
                // sees the normal "this file cannot be used" step and nothing is replaced.
                val snap = try { CashbookCodec.fromMap(rec, mode = mode) } catch (e: CashbookCodec.FormatException) {
                    // The codec's own message is written for whoever reads the code; the cause is what a diagnostic needs, so it travels.
                    throw RestoreFailedException("cashbook record is not usable", e)
                }
                stagedHandoff.stageNew { f -> java.io.FileOutputStream(f).use { it.write(CashbookCodec.seal(CashbookCodec.json(snap), app.cashbookOf(mode).wrapperForStaging())) } }
            }
            return StagedRestore(summary, recovery) // whether THIS restore staged a key, handed to commit() explicitly
        } catch (e: Throwable) {
            staging.close(); app.deleteDatabase(mode.slot.staging)
            throw if (DiskFull.isDiskFull(e)) DiskFullException(e) else e
        } finally { staging.close() }
    }

    /**
     * Replaces the current data with the staged copy. Puts the old data back if the new file will not open.
     * [backupCreatedAt] is the backup's own timestamp, recorded in the new database so its audit trail says the
     * data came from a restore and which backup it was.
     */
    /**
     * Whether the last commit refused to write the budgets file because the one already there could not be read.
     *
     * A restore that replaced a budgets file it could not read destroyed the only copy and said so in a developer log nothing
     * reads (audit, 20 Dec 2026). The write path now refuses; this is how the refusal reaches the screen the merchant is on.
     */
    var lastBudgetsRefusedUnreadable: Boolean = false
    /** The last restore left the budgets file alone because it could not be read AND the backup carried none: it was not cleared. */
    var lastBudgetsClearRefusedUnreadable: Boolean = false
    /** The last restore installed the book and the cashbook but could NOT write the backup's budgets over a readable file: never silent. */
    var lastBudgetsNotWritten: Boolean = false
        private set

    /** True when this book holds a budgets file that cannot be decoded: the state a restore must not silently overwrite. */
    fun currentBudgetsUnreadable(): Boolean = BudgetBook.of(app, mode).unreadable()

    fun commit(staged: StagedRestore, backupCreatedAt: Long = 0L): Boolean {
        lastBudgetsRefusedUnreadable = false
        lastBudgetsClearRefusedUnreadable = false
        lastBudgetsNotWritten = false
        val dir: File = app.getDatabasePath(mode.slot.db).parentFile!!
        // The whole window — close, rename, reopen, finish — runs under the app's own monitor, which is the monitor store() and closeForSwap()
        // are synchronized on. A reminder or backup alarm lands in THIS process (ReminderReceiver and ScheduledBackupReceiver have no
        // android:process), and an alarm that reopened the old book between the close and the rename would leave the live store writing into the
        // file the swap renames to previous-<db>, which expirePrevious deletes once the grace period ends: the merchant's post-restore entries
        // would never reach the restored book and would then vanish. The monitor is reentrant, so the store() call inside this block still runs.
        synchronized(app) {
            app.closeForSwap(mode)
            // Only a restore that staged its own key may move one (the recovery path). A leftover staged key of an earlier restore is never read as this
            // restore's, and swap() takes that as an argument, not as a file that happens to exist.
            mode.slot.swap(dir, app.noBackupFilesDir, staged.keyStagedHere)
            try {
                // create = false: this opens the book the swap just put in place to prove it opens. If it is not there the restore failed and
                // the rollback below runs; making an empty business book here would turn a failed restore into a silent one.
                app.store(mode, create = false).snapshot()
            } catch (e: Throwable) {
                app.closeForSwap(mode); mode.slot.rollback(dir, app.noBackupFilesDir); throw e
            }
            // The hand-off marker goes up BEFORE finish(), not after: finish() is what makes the restore final, so a kill between the two
            // lines used to leave the ledger restored and the cashbook silently not applied (StagedCashbook.waiting read false and the staged
            // file was never applied or deleted). Written with commit(), not apply(), so the marker is on disk before the restore is.
            stagedHandoff.markHandoffOpen(prefs.getBoolean(pk("cashbook_staged_own"), false))
            mode.slot.finish(dir, app.noBackupFilesDir) // finished restore: the next start must not roll it back
            // The budgets are replaced in the same step as the book, inside the same monitor: a budget is a lens over this book's rows, so
            // one left behind would measure a book that is gone and could read «تجاوز» about spending from the file that was replaced
            // (17 Dec 2026). A backup that carried no budgets clears the old file and says so in one line, because the backup itself worked.
            runCatching {
                val book = BudgetBook.of(app, mode)
                // Read before the write, because the write is what replaces it: a file that could not be read is the merchant's old
                // budgets, and a restore that replaced them without a word was the last silent replacement on this path (audit, 19 Dec 2026).
                // Fail closed: a check that throws reads as "not readable", never as "readable". The screen's own read did the opposite
                // (getOrDefault(false)), so a throw there hid the warning and the commit went ahead over a file it could not read
                // (deep check, 22 Dec 2026).
                val oldReadable = runCatching { book.readable() }.getOrDefault(false)
                // Null is the clear: the backup carried no budgets record, so the old file goes with the book it described.
                val restored = budgetsForRestore(staged.summary)
                // replaceUnreadable: this is the caller the store's own guard anticipates. A budgets file that cannot be read has
                // no other exit inside the app - every ordinary write refuses it, and with a plain save the restore refused it too,
                // so a merchant whose file will not open could not get his own backup back (audit, 20 Dec 2026). The file being
                // replaced is unreadable and the replacement is his own backup, and the confirm step says so in words before he
                // taps, so the overwrite is deliberate and not silent. The guard still refuses every other caller.
                // A file that cannot be read is never CLEARED. With a backup that carries no budgets this used to write an empty list
                // over the merchant's only copy of his budgets, and the result still said «تم» (deep check, 22 Dec 2026). A backup that
                // DOES carry budgets still replaces it, and the confirm step says so before the tap: that is the one route back for a
                // file that will not open, and it writes his budgets rather than nothing.
                val ok = when {
                    restored != null -> book.budgetStore().save(restored, replaceUnreadable = true)
                    !oldReadable -> false
                    else -> book.budgetStore().save(emptyList(), replaceUnreadable = true)
                }
                // The merchant is told on the restore result, where he is looking when it happens, not on a screen he may
                // never open: a note that waited for the budgets screen was a restore that quietly emptied his budgets.
                if (!ok && !oldReadable) {
                    // Not a log line he will never see: the restore's own result says this, in words, and the file is untouched.
                    // Two different sentences, because the two cases tell him different things: the backup's budgets were not written,
                    // or the backup had none and his unreadable file was left alone instead of being cleared.
                    lastBudgetsRefusedUnreadable = true
                    lastBudgetsClearRefusedUnreadable = restored == null
                    app.prefsOf(mode).recordStartupFailure("restore: the budgets file could not be read, so it was left exactly as it was and the backup's budgets were not written")
                } else if (!ok) {
                    // The book and the cashbook are installed and the budgets are not. A log line is not enough: the result says it, on the
                    // screen he is looking at, because the old budgets now describe a book that is gone (main, 22 Dec 2026).
                    lastBudgetsNotWritten = true
                    app.prefsOf(mode).recordStartupFailure("restore: the budgets file was not written; the book was restored")
                }
            }.onFailure { e ->
                // The record the backup carried is refused whole by BudgetStore.fromMap rather than read as an empty book, so this is
                // either a backup whose budgets cannot be read or a write that threw. Either way the old file is still there, describing
                // a book that is gone, and that has to be said rather than swallowed by the runCatching above (audit, 19 Dec 2026).
                app.prefsOf(mode).recordStartupFailure("restore: the backup's budgets were not applied (" + (e.message ?: e.javaClass.simpleName) + "); the old budgets file was left in place")
            }
        }
        // The swap is final, so the backup's cashbook (staged by this restore) is owed to the phone: the marker raised above says so.
        // The box rows came back with the book; the box identity is this phone's and did not. A phone with no box of its own
        // adopts the restored book's, or the box screen says "not in a box" over a book full of box rows and no file can be
        // imported into it (Fateh's defect 7, 13 Dec 2026).
        runCatching {
            if (mode == Mode.BUSINESS) {
                val boxes = LedgerRepository(app.db(mode), bookTag = mode.key).boxes().map { it.id to it.name }
                boxIdentityToAdopt(app.prefs.boxId, boxes)?.let { (id, name) -> app.prefs.boxId = id; app.prefs.boxName = name }
            }
        }
        runCatching { app.prefsOf(mode).clearReminderStates() } // reminder state belonged to the old data
        // The restored data is in place and opens. Note the restore in its audit chain; a failure here is reported
        // by nothing else, but it must never turn a good restore into a rollback, so it does not throw.
        runCatching { LedgerRepository(app.db(mode), bookTag = mode.key).recordRestore(backupCreatedAt) }
            .onSuccess { if (it is app.qayyid.domain.Result.Err) app.prefsOf(mode).recordStartupFailure("restore audit note REFUSED " + System.currentTimeMillis() + " " + it.error) }
            .onFailure { app.prefsOf(mode).recordWriteFailure(it) }
        // The replaced files stay as previous-* until the grace period ends, so a restore done by mistake can be
        // undone from the files on disk (BACKUP_AND_RESTORE_DESIGN section 6).
        mode.slot.expirePrevious(dir, app.noBackupFilesDir)
        // The cashbook from the backup replaces the current one (the replaced file stays as the backup copy). A backup without one leaves the current cashbook alone
        // (documented choice: the ledger is replaced, manual cash entries made on this phone are kept; the summary screen shows the backup has none).
        // The restore is now final, so the staged file becomes "pending": it is applied here, or on the next start if the app is killed first.
        // A restore that brought no cashbook must not inherit one an earlier restore left behind (a kept staged file or a pending
        // one): that cashbook belonged to a ledger that has just been replaced, and the confirm screen said this phone's stays.
        stagedHandoff.clearUnreadable()
        if (!prefs.getBoolean(pk("cashbook_staged_own"), false)) stagedHandoff.forget()
        prefs.edit().putBoolean(pk("cashbook_staged_own"), false).apply()
        // A hand-over whose own cashbook cannot be read is a restore that did not apply it, never a plain success.
        val handed = stagedHandoff.handOff { applyPending(fromHandOff = true) }
        if (!handed) {
            // Book-scoped and sanitized: the line names this mode and carries the class and the stable code, never the message. The ledger
            // restore has already committed at this point, so the fact to record is "the book came back, its cash book did not yet".
            val line = stagedHandoff.applyFailure?.let {
                WriteFailure.startupLine("mode " + mode.key + " cashbook hand-over did not apply; the book was restored and the cash book is kept for the next start", it)
            } ?: stagedHandoff.handOverFailure?.let { WriteFailure.handOverLine(mode.key, it.code) }
            if (line != null) runCatching { app.prefsOf(mode).recordStartupFailure(line) }
        }
        return handed
    }

    /**
     * A restore of this mode was ROLLED BACK at start (recover() put the old book back), so the cashbook a half-finished restore staged or
     * marked belongs to a ledger that is not there: applying it would put one restore's cashbook on the other book's ledger. The staged
     * file, the pending one and every flag go with it.
     */
    fun forgetCashbookAfterRollback() {
        stagedHandoff.discardWaiting()
        prefs.edit().putBoolean(pk("cashbook_staged_own"), false).commit()
    }

    /** Applies a committed restore's cashbook that is still waiting. True when nothing is waiting or it was applied; false (file kept for the next try) when it could not be. */
    fun applyPendingCashbook(): Boolean {
        val applied = stagedHandoff.retry { applyPending() }
        if (!applied) {
            // The retry path used to fail silently: the merchant got the warning and the ring got nothing, so this was the one hand-over failure
            // nothing could identify. Same line as the hand-over straight after a restore, from the same closed set.
            val line = stagedHandoff.applyFailure?.let {
                WriteFailure.startupLine("mode " + mode.key + " cashbook hand-over did not apply at start; the cash book is kept for the next try", it)
            } ?: stagedHandoff.handOverFailure?.let { WriteFailure.handOverLine(mode.key, it.code) }
            if (line != null) runCatching { app.prefsOf(mode).recordStartupFailure(line) }
        }
        return applied
    }

    private val stagedHandoff get() = StagedCashbook(stagedCashbook, pendingCashbook,
        { prefs.getBoolean(pk("cashbook_staged_kept"), false) }, { prefs.edit().putBoolean(pk("cashbook_staged_kept"), it).apply() },
        { prefs.getBoolean(pk("cashbook_pending_unreadable"), false) }, { prefs.edit().putBoolean(pk("cashbook_pending_unreadable"), it).putBoolean(pk("cashbook_unreadable_told"), false).apply() },
        { prefs.getBoolean(pk("cashbook_handoff_open"), false) }, { prefs.edit().putBoolean(pk("cashbook_handoff_open"), it).commit() },
        { prefs.getBoolean(pk("cashbook_pending_applied"), false) }, { prefs.edit().putBoolean(pk("cashbook_pending_applied"), it).commit() })

    private fun applyPending(fromHandOff: Boolean = false): Boolean = stagedHandoff.applyPending(
        read = { CashbookCodec.fromMap(mode = mode, m = CashbookCodec.parse(CashbookCodec.unseal(pendingCashbook.readBytes(), app.cashbookOf(mode).wrapperForStaging()))) },
        apply = { snap -> app.cashbookOf(mode).applyBackupRecord(CashbookCodec.toMap(snap)) },
        unreadableIsOk = !fromHandOff)

    /** True once after a pending cashbook turned out unreadable, so the app says so one time and not on every start. */
    fun takePendingUnreadableNotice(): Boolean {
        if (!prefs.getBoolean(pk("cashbook_pending_unreadable"), false) || prefs.getBoolean(pk("cashbook_unreadable_told"), false)) return false
        prefs.edit().putBoolean(pk("cashbook_unreadable_told"), true).apply(); return true
    }

    private val pendingCashbook: File get() = File(app.noBackupFilesDir, mode.cashStem + ".pending")

    private val stagedCashbook: File get() = File(app.noBackupFilesDir, mode.cashStem + ".staged")

    fun discardStaged() { stagedHandoff.discard(); app.deleteDatabase(mode.slot.staging); app.keyCompanion(mode).staged.delete() }


    private fun appVersion() = try { app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "?" } catch (e: Exception) { "?" }
}
