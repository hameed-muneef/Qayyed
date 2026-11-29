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

    @Synchronized fun store(): Store {
        store?.let { return it }
        val key = DatabaseKeyStore(this).getOrCreate()
        val d = QayyidDatabaseFactory.openEncrypted(this, DB_NAME, key)
        db = d
        return Store(d).also { store = it }
    }

    val prefs: app.qayyid.data.Prefs by lazy { app.qayyid.data.Prefs(this) }
    val pin: app.qayyid.data.PinManager by lazy { app.qayyid.data.PinManager(prefs) }

    @Synchronized fun db(): QayyidDatabase { store(); return db!! }

    /** Closes the database so its files can be replaced. The next [store] call reopens whatever is on disk. */
    @Synchronized fun closeForSwap() { db?.close(); db = null; store = null }

    companion object { const val DB_NAME = "qayyid.db"; const val STAGING_NAME = "qayyid-staging.db" }
}
