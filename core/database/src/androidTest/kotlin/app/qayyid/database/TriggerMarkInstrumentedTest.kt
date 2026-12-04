package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The trigger set's stored mark, on a real encrypted book.
 *
 * The mark lives in the database header (PRAGMA application_id) and is what lets a normal open skip the trigger install:
 * a book carrying the current mark costs one header read, and a book carrying none or an older one gets the current
 * triggers installed over it. Whether SQLCipher keeps that header value across a real open, and whether the same value
 * comes back on a second open, are facts about a running database, so they are checked here and not asserted in a comment.
 */
@RunWith(AndroidJUnit4::class)
class TriggerMarkInstrumentedTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val name = "trigger-mark-test.db"
    private val key = ByteArray(32) { (it + 1).toByte() }

    @After fun cleanUp() { ctx.deleteDatabase(name) }

    /** Opens the book the way the app does, so its onCreate/onOpen callback runs, then reads the header mark. */
    private fun mark(): Int {
        val db = QayyidDatabaseFactory.openEncrypted(ctx, name, key)
        try {
            val c = db.openHelper.writableDatabase.query("PRAGMA application_id")
            try {
                c.moveToFirst()
                return c.getInt(0)
            } finally { c.close() }
        } finally { db.close() }
    }

    @Test fun anEncryptedBookCarriesTheCurrentMarkAndKeepsItOnASecondOpen() {
        assertEquals("the first open of a new book must leave the current mark", QayyidDatabase.TRIGGERS_MARK, mark())
        assertEquals("a second open must find the same mark, not a different one", QayyidDatabase.TRIGGERS_MARK, mark())
    }

    @Test fun aBookWrittenBeforeTheMarkExistedIsTreatedAsOutOfDate() {
        assertEquals(QayyidDatabase.TRIGGERS_MARK, mark())
        // The app never writes a zero mark. The test writes one on purpose, standing in for every book written by a build
        // before the mark existed: such a book must be seen as out of date and get the current triggers, not be accepted.
        val db = QayyidDatabaseFactory.openEncrypted(ctx, name, key)
        try { db.openHelper.writableDatabase.execSQL("PRAGMA application_id = 0") } finally { db.close() }
        assertEquals("a zero-mark book must be reinstalled, not accepted as current",
            QayyidDatabase.TRIGGERS_MARK, mark())
    }
}
