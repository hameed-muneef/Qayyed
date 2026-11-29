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

    override fun onCreate() { super.onCreate(); app.qayyid.data.StatementBranding.init(this); app.qayyid.data.ShareStatement.clean(this) }

    @Synchronized fun store(): Store {
        store?.let { return it }
        // An interrupted restore is undone before the database opens (BACKUP_AND_RESTORE_DESIGN section 6).
        if (!recovered) { recovered = true; app.qayyid.database.DatabaseSwap.recover(getDatabasePath(DB_NAME).parentFile!!, DB_NAME, STAGING_NAME) }
        val key = DatabaseKeyStore(this).getOrCreate()
        val d = QayyidDatabaseFactory.openEncrypted(this, DB_NAME, key)
        db = d
        return Store(d).also { store = it }
    }

    val license: app.qayyid.data.LicenseManager by lazy { app.qayyid.data.LicenseManager(this) }
    val prefs: app.qayyid.data.Prefs by lazy { app.qayyid.data.Prefs(this) }
    val pin: app.qayyid.data.PinManager by lazy { app.qayyid.data.PinManager(prefs, bootId = { android.provider.Settings.Global.getInt(contentResolver, "boot_count", -1).toLong() }) }

    @Synchronized fun db(): QayyidDatabase { store(); return db!! }

    /** Closes the database so its files can be replaced. The next [store] call reopens whatever is on disk. */
    @Synchronized fun closeForSwap() { db?.close(); db = null; store = null }

    companion object { const val DB_NAME = "qayyid.db"; const val STAGING_NAME = "qayyid-staging.db" }
}
