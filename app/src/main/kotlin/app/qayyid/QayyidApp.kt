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

    companion object { const val DB_NAME = "qayyid.db" }
}
