package app.qayyid

import android.app.Application
import app.qayyid.data.Store
import app.qayyid.database.DatabaseKeyStore
import app.qayyid.database.QayyidDatabase
import app.qayyid.database.QayyidDatabaseFactory

/** Opens the encrypted database once per process. Blocking: call from a background dispatcher. */
class QayyidApp : Application() {
    @Volatile private var store: Store? = null
    @Volatile private var db: QayyidDatabase? = null
    private var recovered = false

    override fun onCreate() {
        super.onCreate()
        app.qayyid.data.PinTrace.init(this)
        app.qayyid.data.WriteTrace.init(this)
        // Nothing heavy at process start. The 09:00 reminder alarm and the boot receiver also start this process, and the app
        // must cost nothing while the phone is idle: the statement logo and fonts now load on first use (StatementBranding),
        // and the shared-file sweep runs off the main thread instead of inside onCreate.
        app.qayyid.data.StatementBranding.attach(this)
        Thread { runCatching { app.qayyid.data.ShareStatement.clean(this) } }.start()
    }

    @Synchronized fun store(): Store {
        store?.let { return it }
        // An interrupted restore is undone before the database opens (BACKUP_AND_RESTORE_DESIGN section 6). The flag is set only
        // after a successful recovery, so a recovery that throws is retried on the next call in this process.
        if (!recovered) { app.qayyid.database.DatabaseSwap.recover(getDatabasePath(DB_NAME).parentFile!!, DB_NAME, STAGING_NAME, companion = keyCompanion()); recovered = true }
        val key = DatabaseKeyStore(this).getOrCreate()
        val d = QayyidDatabaseFactory.openEncrypted(this, DB_NAME, key)
        db = d
        // A write the database refused is a result, not an exception, so the failure log is fed from here instead of from
        // a catch: one line per refusal, the same shape as every other failed write.
        app.qayyid.database.StorageRefusals.onRefusal = { t -> prefs.recordWriteFailure(t) }
        val st = Store(d)
        // Rates used to live in prefs, which are not in the backup, so a restore wiped them. They live in the book now;
        // this moves any that are still in prefs exactly once, and clears them so the next start does not try again.
        runCatching { if (st.importFxFromPrefs(prefs)) prefs.clearFx() } // flag first, then the prefs; a crash between them only retires them next time
        return st.also { store = it }
    }

    /** The manual-allocation app path, over the same open database as [store]. */
    @Synchronized fun allocations(): app.qayyid.data.PaymentAllocations {
        store() // opens the database if this is the first call in the process
        return app.qayyid.data.PaymentAllocations(db!!)
    }

    /** The database key file and its restore companions, all in no-backup storage. */
    fun keyCompanion() = app.qayyid.database.DatabaseSwap.Companion(
        java.io.File(noBackupFilesDir, "db_key.bin"), java.io.File(noBackupFilesDir, "db_key.new"), java.io.File(noBackupFilesDir, "previous-db_key.bin"))

    val license: app.qayyid.data.LicenseManager by lazy { app.qayyid.data.LicenseManager(this) }
    val prefs: app.qayyid.data.Prefs by lazy { app.qayyid.data.Prefs(this) }
    val cashbook: app.qayyid.data.CashbookStore by lazy {
        app.qayyid.data.CashbookStore(this).also { c ->
            // The write path asks the picker's own question (CashbookAggregator.currencies), so a caller that is not the chip cannot
            // write an entry in a currency the book does not offer. A book that cannot be read skips the check instead of
            // blocking the cashbook: the cashbook has to stay usable when the ledger does not open.
            c.acceptedCurrencies = { runCatching { app.qayyid.data.CashbookAggregator.currencies(store().snapshot(), c.snapshot()) }.getOrNull() }
        }
    }
    val pin: app.qayyid.data.PinManager by lazy { app.qayyid.data.PinManager(prefs, bootId = { android.provider.Settings.Global.getInt(contentResolver, "boot_count", -1).toLong() }) }

    @Synchronized fun db(): QayyidDatabase { store(); return db!! }

    /** Closes the database so its files can be replaced. The next [store] call reopens whatever is on disk. */
    @Synchronized fun closeForSwap() { db?.close(); db = null; store = null }

    companion object { const val DB_NAME = "qayyid.db"; const val STAGING_NAME = "qayyid-staging.db" }
}
