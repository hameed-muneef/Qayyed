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
 * The files in `assets/old` were built from the schema Room exported at versions 1, 2, 3 and 7, with the triggers those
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
    // The version an old file is expected to open at is the CURRENT one, read from the constant the database itself declares.
    // It was the literal 6, so the case failed on every version bump with "expected:<6> but was:<7>" and then "<8>" - a stale
    // expectation, not a broken upgrade (run 49242140889).
    private val currentVersion = DB_SCHEMA_VERSION

    @After fun deleteUpgradedFiles() {
        for (v in listOf(1, 2, 3, 7)) ctx.deleteDatabase(dbName(v))
    }

    private fun dbName(version: Int) = "upgrade-v$version.db"

    /**
     * The asset is in the clear, because a file checked into git cannot be encrypted with a key only this test knows. It
     * is exported into an encrypted file here, so what the app opens is the same schema and the same rows a real old
     * install holds, encrypted with this key.
     *
     * The direction of the export matters. SQLCipher's documented route for turning a plaintext book into an encrypted
     * one is an ENCRYPTED main database with the plaintext file attached under an empty key (API reference, example 5).
     * Doing it the other way round - a plaintext main attaching an encrypted file - leaves the destination in the clear:
     * the plaintext connection has no codec, so the KEY clause does nothing. The keyed open that follows then reads
     * that file as corrupt, SQLite's error handler deletes it, the open is retried on a path that no longer exists, and
     * the test reports "unknown error (code 14): Could not open database", which names neither the export nor the
     * deletion. That is what the first run of this test said, and it cost a CI cycle to trace.
     */
    private fun encryptedCopy(version: Int): String {
        val name = dbName(version)
        val plain = File(ctx.cacheDir, "old-v$version.db")
        testAssets.open("old/v$version.db").use { input -> plain.outputStream().use { input.copyTo(it) } }
        val dest = ctx.getDatabasePath(name)
        dest.parentFile?.mkdirs()
        ctx.deleteDatabase(name)
        System.loadLibrary("sqlcipher")
        // CREATE_IF_NECESSARY, not a bare read-write open: the destination is created here, and if anything ever deletes
        // it mid-test the failure should be a readable one, not a missing-file error that hides its own cause.
        val enc = SQLiteDatabase.openOrCreateDatabase(dest.path, key, null, null)
        try {
            enc.rawExecSQL("ATTACH DATABASE '" + plain.path.replace("'", "''") + "' AS plaintext KEY ''")
            enc.rawExecSQL("SELECT sqlcipher_export('main', 'plaintext')")
            enc.rawExecSQL("DETACH DATABASE plaintext")
            // The version the file was written at has to survive the copy: it is what makes Room run the migrations
            // rather than open it as a new book. sqlcipher_export does not carry user_version (its own documentation
            // says so), so it is set here, on the same handle, rather than trusted or reopened to fix.
            enc.rawExecSQL("PRAGMA user_version = " + version)
        } finally { enc.close() }
        plain.delete()
        assertTrue("the export wrote no file at " + dest.path, dest.exists() && dest.length() > 0L)
        assertFalse("the exported file is in the clear, so the export copied nothing into the cipher",
            isPlaintext(dest))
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

    /**
     * The last release before this one, and the case that matters most: if 7 -> 8 fails, the book does not open on the first
     * launch after the update. The step adds box.created_here with DEFAULT 0, and the exported schema declares the column
     * without a default, which is the one place Room could disagree with the migration and refuse the file.
     *
     * What must survive: the ledger rows and the balance they add up to, the box the book already holds, and the day it
     * already handed to that box. What must be true afterwards: created_here reads 0 for that box (provenance we do not
     * have is not invented), and box_sent_day is there with its row still in it.
     */
    @Test fun aVersion7FileWithABoxOpensAndReadsCreatedHereAsZero() {
        val db = upgrade(7)
        try {
            assertAtCurrentSchema(db)
            val dao = db.ledgerDao()
            // The money: the rows and the balance they add up to are unchanged by the upgrade.
            assertEquals(8_000_000L, dao.entry("d1")!!.amountMinor)
            assertEquals(-2_000_000L, dao.entry("y1")!!.effectMinor)
            assertEquals(6_000_000L, dao.balance("p1", "RECEIVABLE", "YER"))
            // The box the book already held, now carrying the new column.
            val box = dao.box("b1")
            assertNotNull("the box row did not survive the upgrade", box)
            assertEquals("Box", box!!.name)
            assertFalse("a box that existed before the column must not claim it was created here", box.createdHere)
            // The day already handed to that box, still handed off: a lost row would offer the merchant the same day again.
            assertEquals(1, dao.boxSentDayCount())
            assertEquals(listOf("2026-11-29"), dao.boxSentDays("b1"))
        } finally { db.close() }
        assertStillEncrypted(7)
    }

    /** Everything the current schema must have after any upgrade, whichever version the file started at. */
    private fun assertAtCurrentSchema(db: QayyidDatabase) {
        val raw = db.openHelper.readableDatabase
        assertEquals(currentVersion, raw.version)
        val tables = raw.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
        assertTrue("the shared-box tables from v6 are missing: $tables", tables.contains("box") && tables.contains("shared_op"))
        assertTrue("the box_sent_day table from v7 is missing: $tables", tables.contains("box_sent_day"))
        assertTrue("the v8 created_here column is missing", columns(raw, "box").contains("created_here"))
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
        assertFalse("the upgraded file is plain SQLite", isPlaintext(ctx.getDatabasePath(dbName(version))))
    }

    /** True when the file still starts with SQLite's own header, which an encrypted file never does. */
    private fun isPlaintext(file: File): Boolean {
        val header = ByteArray(16)
        file.inputStream().use { it.read(header) }
        return String(header, Charsets.ISO_8859_1).startsWith("SQLite format 3")
    }
}
