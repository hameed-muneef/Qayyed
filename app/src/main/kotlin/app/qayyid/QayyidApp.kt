package app.qayyid

import android.app.Application
import android.content.Context
import app.qayyid.data.BackupController
import app.qayyid.data.Mode
import app.qayyid.data.Store
import app.qayyid.data.WriteFailure
import app.qayyid.database.DatabaseKeyStore
import app.qayyid.database.QayyidDatabase
import app.qayyid.database.QayyidDatabaseFactory

/** Opens the encrypted database once per process. Blocking: call from a background dispatcher. */
class QayyidApp : Application() {
    /**
     * Modes whose restore completion threw in THIS process. A completion that keeps failing (an unmovable staged database) would otherwise
     * leave a marker forever: modeExists stays true, mode() returns that mode, and every store() throws, so the app crashes at launch
     * instead of opening. mode() treats such a mode as not openable for this launch and falls back, while the marker, the staged database
     * and the staged key stay exactly as they are for the next launch to retry. Nothing is deleted and nothing is claimed repaired.
     */
    private val unopenableThisLaunch = java.util.Collections.synchronizedSet(mutableSetOf<Mode>())
    /** The failure that put each unopenable mode there, so a later store() rethrows the same exception instead of running recover() again. */
    private val unopenableCause = java.util.Collections.synchronizedMap(mutableMapOf<Mode, Exception>())
    /** Modes whose kept staged key was already recorded this launch: one line per mode per process. */
    private val keptKeyRecorded = java.util.Collections.synchronizedSet(mutableSetOf<Mode>())


    /** One open database and store per mode. A mode's state is only ever touched through its own entry. */
    private class ModeState { @Volatile var store: Store? = null; @Volatile var db: QayyidDatabase? = null; var recovered = false }
    private val states = Mode.values().associateWith { ModeState() }

    /**
     * The one place a book is opened: its key from the keystore, then the encrypted database. A JVM test substitutes an opener that writes
     * real files and throws, so the create path's all-or-nothing rule is checked where the keystore and the SQLCipher native library are not
     * there. Nothing in the app sets it, and the default below is the only implementation that ships.
     */
    internal var openBook: (Context, Mode) -> QayyidDatabase = { c, m ->
        val key = DatabaseKeyStore(c, dbName = m.slot.db, keyFileName = m.slot.keyFile).getOrCreate()
        QayyidDatabaseFactory.openEncrypted(c, m.slot.db, key)
    }

    override fun onCreate() {
        super.onCreate()
        app.qayyid.data.PinTrace.init(this)
        app.qayyid.data.WriteTrace.init(this)
        // Nothing heavy at process start. The 09:00 reminder alarm and the boot receiver also start this process, and the app
        // must cost nothing while the phone is idle: the statement logo and fonts now load on first use (StatementBranding),
        // and the shared-file sweep runs off the main thread instead of inside onCreate.
        app.qayyid.data.StatementBranding.attach(this)
        // A validate that the system killed leaves a full encrypted scratch copy behind (qayyid-validate-<mode>-<id>.db, plus its
        // -wal/-shm/-journal). Every one of them is a whole book on disk, so they are swept at process start, in both modes' directory.
        // This lists the directory once at start, so it can also catch a scratch file of a validate that has just begun. That is safe for a
        // reason that is not "it belongs to another process": the validate that created it holds the file open, so unlinking the name leaves
        // the open file descriptor and its inode alive until that validate closes it, and the validate's own work is unaffected.
        // Off the main thread: this process may have been started by the alarm or the boot receiver, which must cost nothing on the main
        // thread. An Exception is swallowed (a scratch file that cannot be listed is not a reason to fail the start); an Error is not.
        Thread { try { sweepValidateScratch() } catch (_: Exception) { } }.start()
        Thread { runCatching { app.qayyid.data.ShareStatement.clean(this) } }.start()
        // The cashbook switch an older build wrote for the whole install is moved in store(m), against the book that actually opens: startup
        // can fall back to business when the saved book is missing or will not open, and migrating here against the saved pointer gave the
        // value to a book the merchant was not looking at (Fateh, 15 Dec 2026).
    }

    /** The app's one settings file, read without going through [prefs] (which needs [mode]). */
    private fun rawPrefs() = getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE)

    /** Removes any scratch database a killed validate left behind. They are ours by name, and nothing else ever opens one. */
    private fun sweepValidateScratch() {
        val dir = getDatabasePath(DB_NAME).parentFile ?: return
        val stale = dir.listFiles()?.filter { it.name.startsWith("qayyid-validate-") }.orEmpty()
        stale.forEach { f ->
            f.delete()
            listOf("", "-wal", "-shm", "-journal").forEach { java.io.File(f.path + it).delete() }
        }
    }

    /**
     * A book the app could not show this launch, so the merchant is told which one and why instead of landing in the other book
     * as though it were his.
     *
     * [unreadable] distinguishes a database or key that would not open from one that is not on the phone at all; [cashRows] is
     * how many cashbook rows of that book are still on the device, which is what makes a fresh ledger beside old cash rows look
     * like the merchant's own book.
     */
    class ModeFallback(val saved: Mode, val unreadable: Boolean, val cashRows: Int)

    @Volatile var fallback: ModeFallback? = null

    /**
     * One line about the last restore, for the merchant: a staging copy that was discarded, or a book put back as it was. Read
     * once by the screen that shows it, then cleared, the way the cashbook's recovery notice works.
     */
    @Volatile private var restoreNotice: String? = null

    fun takeRestoreNotice(): String? = restoreNotice.also { restoreNotice = null }

    /**
     * Records the fallback once per (book, reason): mode() is asked on nearly every screen, and reading the cashbook file each
     * time would open a store for a question whose answer cannot change within the launch.
     */
    private fun noteFallback(m: Mode, unreadable: Boolean) {
        val cur = fallback
        if (cur != null && cur.saved == m && cur.unreadable == unreadable) return
        fallback = ModeFallback(m, unreadable, runCatching { cashbookOf(m).snapshot().entries.size }.getOrDefault(0))
    }

    /**
     * Whether this book was on the phone before. A book the merchant made is a book whose loss must not look like a first
     * creation: the flag is written the first time a book opens or is made, and an install that predates the flag is read from
     * the mode's own settings, which only that book ever wrote. Business is always present, so it is never "gone".
     */
    fun modeSeen(m: Mode): Boolean =
        m == Mode.BUSINESS || rawPrefs().getBoolean("mode_seen_" + m.key, false) ||
            prefsOf(m).sp.all.keys.any { it.startsWith(m.prefPrefix) }

    fun markModeSeen(m: Mode) { rawPrefs().edit().putBoolean("mode_seen_" + m.key, true).apply() }

    /** The mode the app is showing now. Read from prefs each time: it is written last in a switch, after the target opened. */
    /**
     * The book the phone is on, read from the saved pointer and nothing else: no fallback, no note, no book opened.
     *
     * [mode] is the wrong answer for a background caller that only has to decide where a diagnostic line belongs: it falls back to business
     * when the saved book cannot be opened this launch, and it records that fallback. A receiver filing a line must not change what the next
     * launch does, and the fact belongs to the book it happened in even when that book is the one that is unopenable today.
     */
    fun savedMode(): Mode = Mode.fromKey(rawPrefs().getString("mode", null))

    fun mode(): Mode {
        // Read the saved mode STRAIGHT from SharedPreferences, never through [prefs]: prefs is the active mode's settings
        // (prefsOf(mode())), so going through it here would be mode() -> prefs -> mode() with no base case.
        val m = Mode.fromKey(rawPrefs().getString("mode", null))
        if (m == Mode.BUSINESS) return m
        if (modeExists(m) && m !in unopenableThisLaunch) return m
        if (m in unopenableThisLaunch) {
            // Its restore completion threw earlier in this process. The app opens in business for this launch, and the saved pointer is left
            // ALONE: the next launch must read this mode again, so that its recover() runs and the retry this record promises actually
            // happens. Writing business here would strand the book (the next launch would never look at the mode, so nothing would retry it).
            noteFallback(m, unreadable = true)
            return Mode.BUSINESS
        }
        // Its database is not there at all (a createMode that failed, data cleared under it). The pointer is NOT rewritten: the book
        // is the merchant's, and a launch is no place to decide he has moved to the other one. The app opens the business book only
        // so a screen can be drawn, [fallback] says which book is missing, and MainActivity names it before anything is recorded.
        noteFallback(m, unreadable = false)
        return Mode.BUSINESS
    }

    /**
     * True when the mode has a database on disk. A background run (reminders, scheduled backup) asks this first and never creates a mode.
     * A restore interrupted between the two renames of the swap leaves no active file yet, and the data is sitting in previous-<db>:
     * the marker, or that undo copy, says the mode is there, so the mode must not look absent (store() finishes the restore before
     * it opens anything, and recover() creates nothing).
     */
    fun modeExists(m: Mode): Boolean {
        if (dbPresent(m)) return true
        val dir = getDatabasePath(m.slot.db).parentFile ?: return false
        // A swap marker means a restore of this mode was interrupted and store() will finish it (complete it or roll it back).
        // An undo copy ALONE does not make the mode exist: after "start over" the previous-<db> copy is the old book waiting out its
        // grace period, and counting it would undo the start over and strand the phone on the key screen.
        return java.io.File(dir, m.slot.marker).exists()
    }

    private fun dbPresent(m: Mode): Boolean = getDatabasePath(m.slot.db).let { it.exists() && it.length() > 0L }

    /**
     * The owner's retry from the recovery screen: forget this launch's give-up for [m], so the next store(m) runs the completion again.
     * Nothing is deleted and nothing is claimed repaired; if the same obstacle is still there, the same failure comes back.
     */
    @Synchronized fun retryUnopenable(m: Mode) {
        unopenableCause.remove(m)
        unopenableThisLaunch.remove(m)
    }

    /**
     * Thrown by [store] when [mode]'s store could not be opened this launch: its restore completion failed, or the database could not be
     * opened. It carries the mode, so the screen names the book that actually failed instead of asking app.mode() (which has already
     * fallen back to business by then) and [cause] keeps the original exception for DbKeyProblem.classify.
     */
    class ModeOpenFailedException(val mode: Mode, cause: Throwable) :
        Exception(cause.message ?: cause.javaClass.simpleName, cause)

    /** Thrown by [store] with create = false when the mode has no database: a background caller must not make one. */
    class ModeMissingException(val mode: Mode) : Exception("mode " + mode.key + " has no database")

    @Synchronized fun store(): Store = store(mode())

    /**
     * The store of [m] for the screens and the first run: only the BUSINESS mode is made on first use (an install always had one). The personal
     * mode is never made by this call; it is made by [createMode] on an explicit user action, so a background run cannot make it.
     */
    @Synchronized fun store(m: Mode): Store = store(m, create = m == Mode.BUSINESS)

    /** The one place a mode is made: the personal mode on the owner's choice, or a restore of a personal file. Auto backup starts OFF with no folder (nothing is inherited). */
    /** True when ANY mode exists (a database file or a swap marker): a fresh install has none, and only a fresh install may make one unasked. */
    fun hasAnyMode(): Boolean = Mode.values().any { modeExists(it) }

    /**
     * Writes the active mode straight to the install prefs. Two callers, and both are deliberate: the fresh-install restore, where there is
     * nothing to switch away from, and the mode switch, which calls it as the LAST statement of the block that moves the in-memory state
     * (the target is opened first, so nothing is written for a book that would not open).
     */
    fun writeModePref(m: Mode) { rawPrefs().edit().putString("mode", m.key).commit() }

    /**
     * Makes [m] and returns its store. All or nothing on disk: a mode that was made but cannot be opened is REMOVED, not left looking like a
     * book. Otherwise the phone could be stranded on the other book for good (a database file on disk makes [modeExists] true while every
     * store(m) throws), and a one-tap switch would be able to cause exactly that.
     */
    @Synchronized fun createMode(m: Mode): Store {
        // Debug builds only (WriteTrace is a no-op outside a debuggable build): the trace that says a create was reached at all, because a
        // switch that never made a book and a switch that made one and lost it look identical from the screen.
        app.qayyid.data.WriteTrace.log("createMode[" + m.key + "] start")
        // A create is all or nothing, and the decision is the OPEN's, not the file's: a database file of non-zero length already reads as
        // present before anything has proved that it opens, so keying the take-back on modeExists would keep exactly the half-made book this
        // has to remove. Any failure on the way to an open book (the store, the key, or the forced open below) leaves no file, no cached
        // instance and no silence behind.
        //
        // ONLY for a book that is not there. The take-back below deletes whatever database sits at the mode's path, so calling this on a book
        // that already exists would delete the owner's book the moment its open failed. That protection lives in the CALLERS, not here: a
        // switch makes a book only when modeExists is false, and a fresh-install restore only when the phone has no book at all.
        val st = try {
            val made = store(m, create = true)
            // Room opens lazily, so right after a create the database may still be closed: modeExists would read false for a book that was
            // just made, background runs would skip it, and the launch fallback could send the app back to business. This one trivial query
            // forces it open and the schema created before this returns, and its failure is what says the book was not made.
            val db = states.getValue(m).db ?: throw IllegalStateException("mode " + m.key + " was created without a database")
            db.openHelper.writableDatabase.query("SELECT count(*) FROM sqlite_master").use { it.moveToFirst() }
            // The book is marked as having existed only once it has actually opened. Marked before this point, a create that failed -
            // a key file that could not be written is the case - left "this book was here" behind with no book, so the merchant's next
            // tap was treated as replacing a book he had lost and raised the create confirmation instead of switching. A book that
            // never opened is not a book that is gone.
            markModeSeen(m)
            made
        } catch (e: kotlinx.coroutines.CancellationException) {
            // The file's pattern: a cancelled caller stays cancelled instead of being reported as a book that would not open.
            throw e
        } catch (e: Throwable) {
            closeForSwap(m)
            val path = getDatabasePath(m.slot.db)
            listOf("", "-wal", "-shm", "-journal").forEach { suffix -> java.io.File(path.path + suffix).delete() }
            val why = e.message ?: e.javaClass.simpleName
            app.qayyid.data.WriteTrace.log("createMode[" + m.key + "] failed and was taken back: " + why)
            // Filed in the book the merchant is actually in, never under the mode this failed for: that mode has no book, and a line
            // written under its prefix is exactly what made modeSeen() read true for a book that was never made - one failed create
            // then told the next tap the book had been here and raised the "your book disappeared" confirmation (run 49316089331).
            // Nothing is written under a mode that has no book, so nothing can stand in for one.
            runCatching { prefsOf(mode()).recordStartupFailure(app.qayyid.data.WriteFailure.startupLine("createMode " + m.key + " failed and was taken back", e)) }
            // The next attempt therefore starts from nothing instead of finding a book that exists and throws. A failure the open already
            // wrapped keeps its own cause; anything else is wrapped so the caller always gets the mode together with the reason.
            throw if (e is ModeOpenFailedException) e else ModeOpenFailedException(m, e)
        }
        app.qayyid.data.WriteTrace.log("createMode[" + m.key + "] opened")
        return st
    }

    /**
     * The store of [m]. With [create] false it throws [ModeMissingException] instead of making an empty database and key.
     * An interrupted restore of THIS mode is undone first, once per mode in this process (the flag is per mode: opening one mode
     * never marks the other's recovery check done). The flag is set only after a successful recovery.
     */
    @Synchronized fun store(m: Mode, create: Boolean): Store {
        // A mode whose completion already failed this launch: throw the SAME failure again. Running recover() again would fail again,
        // append another record, and leave the caller with a different exception than the one the launch classified.
        unopenableCause[m]?.let { throw ModeOpenFailedException(m, it) }
        val st0 = states.getValue(m)
        st0.store?.let { return it }
        // An interrupted restore of THIS mode is finished FIRST, before the existence check: recover() acts only when a marker or a
        // previous-<db> copy is there and creates nothing, and a restore killed between the two renames leaves the active file
        // missing with the data in previous-<db>. Checking existence first would throw ModeMissingException and leave that data
        // unreachable: the mode would look absent, background runs would skip it, and the launch fallback could hide it.
        // A restore staged but never committed (stage() ran, commit() never did) leaves a staged database and its staged key and nothing
        // else. recover() deletes those as scratch, which is right for the bytes but would be silent, so the abandonment is recorded here
        // BEFORE recover runs. It is not a mode: the owner can restore again from the screen, and the backup file is untouched.
        val abandonedStaged = run {
            val dir = getDatabasePath(m.slot.db).parentFile
            // The staged key is NOT required: an ordinary restore stages no key (only a lost-key recovery does), and its abandoned staged
            // book must be recorded just the same. Neither is the active book's absence: an abandoned stage over a book that IS there is
            // discarded exactly the same way, and that is the case that used to leave no trace at all, so the merchant was told nothing
            // while a restore he had started quietly did not happen.
            dir != null && !java.io.File(dir, m.slot.marker).exists() && java.io.File(dir, m.slot.staging).exists()
        }
        if (abandonedStaged) {
            runCatching { prefsOf(m).recordStartupFailure("abandoned staged restore of " + m.key + " discarded " + System.currentTimeMillis()) }
            // Said once, on the first screen that asks. Only here: the marker branches in recover() are a restore that finished or is
            // about to, and telling the merchant "it did not happen" there would be false.
            restoreNotice = app.qayyid.S.restoreAbandonedNotice
        }
        if (!st0.recovered) {
            try {
                val rolledBack = app.qayyid.database.DatabaseSwap.recover(getDatabasePath(m.slot.db).parentFile!!, m.slot.db, m.slot.staging, companion = keyCompanion(m), marker = m.slot.marker)
                st0.recovered = true
                // The book this mode has now is the OLD one, so a cashbook a half-finished restore staged or marked is owed to a ledger that
                // is not there: applying it would put one restore's cashbook on the other book's ledger. Dropped with its flags.
                if (rolledBack) {
                    runCatching { BackupController(this, m).forgetCashbookAfterRollback() }
                    // The book the merchant is about to see is the one from before the attempt, and nothing used to say so.
                    restoreNotice = app.qayyid.S.restoreRolledBackNotice
                }
                // recover() keeps a staged key in one state only: the active database is present and its key is not, so that key is the only one
                // that opens the book and is left on disk for a human instead of deleted. Invisible otherwise (the owner gets the key screen, support
                // sees nothing), so it is recorded once per mode per process.
                run {
                    val dir = getDatabasePath(m.slot.db).parentFile
                    val c = keyCompanion(m)
                    if (dir != null && app.qayyid.database.DatabaseSwap.keptStagedKey(dir, m.slot.db, c) && keptKeyRecorded.add(m)) {
                        // One line per LAUNCH while the state persists, not one ever: keptKeyRecorded gives that (once per process per mode). The ring
                        // is ten lines shared by both modes, so a launch writes at most this one.
                        runCatching {
                            prefsOf(m).recordStartupFailure("mode " + m.key + " KEPT the staged key " + c.staged.name + ": the database " + m.slot.db + " is present and its active key " + c.active.name + " is not. The key is kept because the active key is absent, NOT because it opens this book: on its own it opens nothing, and the book cannot be opened until a restore from the backup file gives it a key. The next restore from the key screen deletes it and gives the restored book a fresh key; the previous key copy is stale. Only the backup file can bring this book back " + System.currentTimeMillis())
                        }
                    }
                }
            } catch (e: Exception) {
                // The completion failed. Nothing was deleted (complete() deletes nothing on a failure path), so the marker, the staged database
                // and the staged key are all still there for the next launch. This launch gives up on the mode: mode() falls back so the app
                // opens, and store() of this mode keeps throwing, so nothing can be written into the other book in its place.
                unopenableThisLaunch.add(m)
                // Recorded ONCE per mode per process, in THIS mode's own ten-line ring (Prefs stores it under the mode prefix), so the
                // line names the book by where it lives and nothing is filed under the other book. Without the guard a launch would fill
                // the ten lines with one failure repeated.
                if (unopenableCause.putIfAbsent(m, e) == null) runCatching {
                    val line = WriteFailure.startupLine("mode " + m.key + " restore completion FAILED; the book was not opened this launch, nothing was changed, and the next launch retries it", e)
                    prefsOf(m).recordStartupFailure(line)
                    // And once in the book the launch actually lands on, because that is the ring the merchant will be looking at. The failing
                    // mode keeps its own line - the fact belongs to that book - but a line only in a book nobody can open this launch is a line
                    // nobody reads: the merchant sees the other book's log, finds nothing, and is told nothing about the book that failed. The
                    // launch falls back to the business book, so that is the second ring. Bounded the same way: once per mode per process.
                    if (m != Mode.BUSINESS) runCatching { prefsOf(Mode.BUSINESS).recordStartupFailure(line) }
                }
                // Wrapped, not rethrown raw: this is the FIRST failure and the only one the launch ever sees, so the mode has to travel with it
                // (MainActivity falls back to app.mode(), which has already fallen back to business, and would name the wrong book).
                throw ModeOpenFailedException(m, e)
            }
        }
        if (!create && !modeExists(m)) {
            // A restore staged but never committed (stage() ran, commit() never did) leaves a staged database and its staged key and
            // nothing else. It is not a mode: it is an abandoned restore, and it is discarded here deliberately, with a record, rather
            // than opened as an empty book or left looking like a mode that exists. The backup file itself is untouched, so the owner
            // can restore again from the screen.
            throw ModeMissingException(m)
        }
        val d = openBook(this, m)
        st0.db = d
        // From here on this book is known to have existed: losing it must be told apart from a first creation.
        markModeSeen(m)
        // A write the database refused is a result, not an exception, so the failure log is fed from here instead of from
        // a catch: one line per refusal, the same shape as every other failed write.
        // The sink is registered for THIS mode's tag, so the refusal that arrives is filed against the book that refused it even if
        // the other book opens next: the repository carries its own tag, and opening a book no longer replaces a single callback.
        app.qayyid.database.StorageRefusals.listen(m.key) { t -> prefsOf(m).recordWriteFailure(t) }
        // The cashbook switch an older build wrote once for the whole install is moved here, against the book that actually opens. It is
        // moved once (the marker is install-level), so opening the second book later does not re-run it, and it is moved in the same edit
        // that retires the old install-wide failure lines.
        prefsOf(m).moveLegacyCashbookSwitch(m)
        val st = Store(d, m)
        // Exchange rates are not stored any more: the one-currency sheet asks for them every time. Two things happen on
        // every open, in this order. First the old prefs copy is retired (it pre-dates modes and belongs to the business
        // book). Then any rate rows the book still carries are deleted, naming the codes: a book restored from a legacy
        // backup is cleaned here on the next open instead of resurrecting stale rates, and a book with no rates costs a
        // keyed read and writes nothing at all.
        if (m == Mode.BUSINESS) runCatching { prefs.clearFx() }
        runCatching { st.clearStoredRates() }
        return st.also { st0.store = it }
    }

    /** The manual-allocation app path, over the same open database as [store] (the active mode's). */
    @Synchronized fun allocations(): app.qayyid.data.PaymentAllocations {
        store() // opens the database if this is the first call in the process
        val m = mode()
        return app.qayyid.data.PaymentAllocations(states.getValue(m).db!!, bookTag = m.key)
    }

    /** The database key file and its restore companions of [m], all in no-backup storage. */
    fun keyCompanion(m: Mode) = m.slot.companion(noBackupFilesDir) // no default: a key path belongs to a named mode, never to whatever is active

    val license: app.qayyid.data.LicenseManager by lazy { app.qayyid.data.LicenseManager(this) }
    private val modePrefs: Map<Mode, app.qayyid.data.Prefs> by lazy { Mode.values().associateWith { app.qayyid.data.Prefs(this, it) } }
    /** The settings of one mode. Background work (reminders, scheduled backup, a restore) takes its mode from the caller and uses this, never [prefs]. */
    fun prefsOf(m: Mode): app.qayyid.data.Prefs = modePrefs.getValue(m)
    /** The active mode's settings, for the screens. The install-level ones (PIN, theme, language, license) are the same in both. */
    val prefs: app.qayyid.data.Prefs get() = prefsOf(mode())
    private val cashbooks: Map<Mode, app.qayyid.data.CashbookStore> by lazy {
        Mode.values().associateWith { m ->
            app.qayyid.data.CashbookStore(this, m).also { c ->
                // The write path asks the picker's own question (CashbookAggregator.currencies) against THIS mode's own ledger, passed by
                // mode, never "whatever store is current". A book that cannot be read skips the check instead of blocking the cashbook.
                c.acceptedCurrencies = { runCatching { app.qayyid.data.CashbookAggregator.currencies(store(m, create = false).snapshot(), c.snapshot()) }.getOrNull() }
            }
        }
    }
    fun cashbookOf(m: Mode): app.qayyid.data.CashbookStore = cashbooks.getValue(m)
    /** The active mode's cashbook. Callers that act for a captured mode use [cashbookOf] with it. */
    val cashbook: app.qayyid.data.CashbookStore get() = cashbookOf(mode())
    val pin: app.qayyid.data.PinManager by lazy { app.qayyid.data.PinManager(prefs, bootId = { android.provider.Settings.Global.getInt(contentResolver, "boot_count", -1).toLong() }) }

    @Synchronized fun db(): QayyidDatabase = db(mode())
    @Synchronized fun db(m: Mode): QayyidDatabase { store(m); return states.getValue(m).db!! }

    /** Closes the active mode's database so its files can be replaced. The next [store] call reopens whatever is on disk. */
    @Synchronized fun closeForSwap() = closeForSwap(mode())
    @Synchronized fun closeForSwap(m: Mode) { val s = states.getValue(m); s.db?.close(); s.db = null; s.store = null }

    companion object { const val DB_NAME = "qayyid.db"; const val STAGING_NAME = "qayyid-staging.db" }
}
