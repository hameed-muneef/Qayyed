package app.qayyid.database

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.zetetic.database.sqlcipher.SQLiteDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * A merchant's phone upgrading over an old install: the database file his released build wrote, opened by this one.
 *
 * The files in `assets/old` were built from the schema Room exported at versions 1, 2 and 3, with the triggers those
 * builds installed on create and a small book in them (see `ci/make-old-db-assets.py`). They are checked in rather than
 * built here, because a file this code produced would agree with this code by construction and prove nothing about an
 * install that predates it.
 *
 * The upgrade runs through the same factory the app uses, on an encrypted file, on a device: that is the path a real
 * upgrade takes, and the one place a migration can fail while the JVM tests stay green.
 */
@RunWith(AndroidJUnit4::class)
class OldFileUpgradeInstrumentedTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val testAssets = InstrumentationRegistry.getInstrumentation().context.assets

    /** A fixed passphrase: the asset in git cannot be encrypted with a key only a device could hold. */
    private val key = "qayyid-upgrade-test-passphrase-01"

    /** The version the app's own @Database declares. A bump that forgets an upgrade test fails here first. */
    private val currentVersion = 6

    @After fun deleteUpgradedFiles() {
        for (v in 1..3) ctx.deleteDatabase(dbName(v))
    }

    private fun dbName(version: Int) = "upgrade-v$version.db"

    /**
     * The asset is in the clear, because a file checked into git cannot be encrypted with a key only this test knows. It
     * is exported into an encrypted file here, so what the app opens is the same schema and the same rows a real old
     * install holds, encrypted with this key. SQLCipher refuses to rekey a plaintext database and says so in its own
     * error; its supported route for exactly this is ATTACH plus sqlcipher_export, which is what this does.
     */
    private fun encryptedCopy(version: Int): String {
        val name = dbName(version)
        val plain = File(ctx.cacheDir, "old-v$version.db")
        testAssets.open("old/v$version.db").use { input -> plain.outputStream().use { input.copyTo(it) } }
        val dest = ctx.getDatabasePath(name)
        dest.parentFile?.mkdirs()
        ctx.deleteDatabase(name)
        System.loadLibrary("sqlcipher")
        val src = SQLiteDatabase.openDatabase(plain.path, "", null, SQLiteDatabase.OPEN_READWRITE, null)
        try {
            src.rawExecSQL("ATTACH DATABASE '" + dest.path.replace("'", "''") + "' AS encrypted KEY '" + key.replace("'", "''") + "'")
            src.rawExecSQL("SELECT sqlcipher_export('encrypted')")
            src.rawExecSQL("DETACH DATABASE encrypted")
        } finally { src.close() }
        plain.delete()
        // The version the file was written at has to survive the copy: it is what makes Room run the migrations rather
        // than open it as a new book. Set explicitly rather than trusted, because getting it wrong looks like a
        // brand-new empty database instead of a failure.
        val enc = SQLiteDatabase.openDatabase(dest.path, key, null, SQLiteDatabase.OPEN_READWRITE, null)
        try { enc.rawExecSQL("PRAGMA user_version = " + version) } finally { enc.close() }
        return name
    }

    private fun upgrade(version: Int): QayyidDatabase =
        QayyidDatabaseFactory.openEncrypted(ctx, encryptedCopy(version), key.toByteArray())

    @Test fun aVersion1FileUpgradesAndItsStoredSpreadIsVoided() {
        val db = upgrade(1)
        try {
            assertAtCurrentSchema(db)
            val dao = db.ledgerDao()
            val row = dao.allAllocations().single()
            assertEquals("auto", row.origin)
            assertNotNull("the old writer's stored spread must be voided", row.voidedAt)
            assertEquals(0L, dao.allocatedToDebt("d1"))
            // The payment still counts: the book reads it as automatic and spreads it at read time.
            assertEquals(6_000_000L, dao.balance("p1", "RECEIVABLE", "YER"))
            assertEquals("Salem", dao.party("p1")!!.name)
        } finally { db.close() }
        assertStillEncrypted(1)
    }

    @Test fun aVersion2FileKeepsTheAllocationItsOwnerPlaced() {
        val db = upgrade(2)
        try {
            assertAtCurrentSchema(db)
            val dao = db.ledgerDao()
            val row = dao.allAllocations().single()
            assertEquals("manual", row.origin)
            assertNull("a hand-placed allocation must not be voided", row.voidedAt)
            assertEquals(2_000_000L, dao.allocatedToDebt("d1"))
            assertEquals(6_000_000L, dao.balance("p1", "RECEIVABLE", "YER"))
        } finally { db.close() }
        assertStillEncrypted(2)
    }

    @Test fun aVersion3FileKeepsItsAuditTrailAndEveryAmount() {
        val db = upgrade(3)
        try {
            assertAtCurrentSchema(db)
            val dao = db.ledgerDao()
            assertEquals("", dao.entry("d1")!!.purpose)          // an ordinary entry stays ordinary
            assertEquals(8_000_000L, dao.entry("d1")!!.amountMinor)
            assertEquals(-2_000_000L, dao.entry("y1")!!.effectMinor)
            assertEquals(1, dao.auditAll().size)                 // the audit chain is untouched
            assertEquals(6_000_000L, dao.balance("p1", "RECEIVABLE", "YER"))
        } finally { db.close() }
        assertStillEncrypted(3)
    }

    /** Everything the current schema must have after any upgrade, whichever version the file started at. */
    private fun assertAtCurrentSchema(db: QayyidDatabase) {
        val raw = db.openHelper.readableDatabase
        assertEquals(currentVersion, raw.version)
        val tables = raw.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
        assertTrue("the shared-box tables from v6 are missing: $tables", tables.contains("box") && tables.contains("shared_op"))
        assertTrue("the v4 purpose column is missing", columns(raw, "ledger_entry").contains("purpose"))
        assertTrue("the v5 audit reason column is missing", columns(raw, "audit_log").contains("reason"))
        assertTrue("integrity check failed", LedgerRepository(db).verifyAll().isEmpty())
    }

    private fun columns(db: SupportSQLiteDatabase, table: String): List<String> =
        db.query("PRAGMA table_info(`$table`)").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
        }

    /** The upgrade must not leave the book in the clear: the file a merchant ends up with is still encrypted. */
    private fun assertStillEncrypted(version: Int) {
        val header = ByteArray(16)
        ctx.getDatabasePath(dbName(version)).inputStream().use { it.read(header) }
        assertFalse("the upgraded file is plain SQLite", String(header, Charsets.ISO_8859_1).startsWith("SQLite format 3"))
    }
}
