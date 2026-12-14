package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.backup.Qyb
import app.qayyid.backup.Secret
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

/**
 * The days a box already handed to WhatsApp live in the book (schema 7), so a restore or a second phone keeps them.
 *
 * Fateh's bar for this piece (14 Dec 2026): the row is idempotent, leaving and rejoining keeps it, a backup round-trip carries it, an
 * older reader ignores the field and an older file restores with none, and the 6 -> 7 migration only adds the table.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BoxSentDayTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private val dbs = mutableListOf<QayyidDatabase>()
    private val pw = "كلمة سر 123".toCharArray()
    private val rk = ByteArray(32) { (it * 3).toByte() }

    @Before fun setUp() {
        db = QayyidDatabaseFactory.inMemoryForTests(ctx); dbs += db
        repo = LedgerRepository(db, clock = { TestClock.at(1_000L) })
        repo.setupBusiness("متجر", "YE", listOf("YER"))
    }

    @After fun tearDown() = dbs.forEach { it.close() }

    private fun staging(): QayyidDatabase = QayyidDatabaseFactory.inMemoryStagingForTests(ctx).also { dbs += it }

    @Test fun theSameDayIsOneRow() {
        repo.ensureBox("BOX23456", "صندوق")
        repo.markBoxDaySent("BOX23456", "2026-12-10")
        repo.markBoxDaySent("BOX23456", "2026-12-10")
        repo.markBoxDaySent("BOX23456", "2026-12-11")
        assertEquals(setOf("2026-12-10", "2026-12-11"), repo.boxSentDays("BOX23456"))
        assertEquals(2, db.ledgerDao().boxSentDayCount())
    }

    @Test fun leavingAndRejoiningKeepsTheDays() {
        repo.ensureBox("BOX23456", "صندوق")
        repo.markBoxDaySent("BOX23456", "2026-12-10")
        repo.deleteBox("BOX23456")
        assertNull("the box row is gone after leaving", repo.box("BOX23456"))
        repo.ensureBox("BOX23456", "صندوق")
        assertEquals("rejoining lost the days already handed off", setOf("2026-12-10"), repo.boxSentDays("BOX23456"))
    }

    @Test fun aBackupCarriesTheDaysAndRestoresThem() {
        repo.ensureBox("BOX23456", "صندوق")
        repo.markBoxDaySent("BOX23456", "2026-12-09")
        repo.markBoxDaySent("BOX23456", "2026-12-10")
        val out = ByteArrayOutputStream()
        BackupService(db).export(out, pw, rk, "test", now = 5L, iterations = 1000, mode = app.qayyid.backup.BackupMode.BUSINESS)
        val dst = staging()
        BackupService.restoreInto(dst, out.toByteArray(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(setOf("2026-12-09", "2026-12-10"), LedgerRepository(dst, clock = { TestClock.at(1_000L) }).boxSentDays("BOX23456"))
    }

    @Test fun theBoxRecordCarriesTheDaysAsAnOptionalField() {
        val box = BoxEntity("BOX23456", "صندوق", 5L)
        val withDays = Rows.boxWithDays(box, listOf("2026-12-10", "2026-12-11"))
        assertEquals("2026-12-10,2026-12-11", withDays["days"])
        assertEquals(listOf("2026-12-10", "2026-12-11"), Rows.boxDays(withDays))
        // A book that never handed a day off writes the record exactly as before.
        assertNull(Rows.boxWithDays(box, emptyList())["days"])
    }

    @Test fun anOlderReaderIgnoresTheDaysField() {
        // The older reader is Rows.box: it reads id, name and created_at and knows nothing about a days key. A newer file must not make
        // it fail, and it must land the same box.
        val row = linkedMapOf<String, Any?>("id" to "BOX23456", "name" to "صندوق", "created_at" to 5L, "days" to "2026-12-10")
        val read = Rows.box(row)
        assertEquals("BOX23456", read.id)
        assertEquals("صندوق", read.name)
        assertEquals(5L, read.createdAt)
    }

    @Test fun anOlderFileWithoutDaysRestoresWithNone() {
        // An older file has no days key at all. Reading it gives no days and writes none.
        val row = linkedMapOf<String, Any?>("id" to "BOX23456", "name" to "صندوق", "created_at" to 5L)
        assertTrue(Rows.boxDays(row).isEmpty())
    }

    /**
     * A box made here travels as made here: a restore onto another phone must not turn a known history into an unknown one.
     */
    @Test fun aBackupCarriesThatTheBoxWasMadeHere() {
        repo.ensureBox("BOX23456", "صندوق", createdHere = true)
        val out = ByteArrayOutputStream()
        BackupService(db).export(out, pw, rk, "test", now = 5L, iterations = 1000, mode = app.qayyid.backup.BackupMode.BUSINESS)
        val dst = staging()
        BackupService.restoreInto(dst, out.toByteArray(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertTrue("a restored box made here came back as joined", LedgerRepository(dst, clock = { TestClock.at(1_000L) }).boxCreatedHere("BOX23456"))
    }

    /** An older file has no such key: the box reads as joined, which shows the line rather than hiding it. */
    @Test fun anOlderFileMakesTheBoxJoined() {
        val row = linkedMapOf<String, Any?>("id" to "BOX23456", "name" to "صندوق", "created_at" to 5L)
        assertFalse("a file with no created_here key must read as joined", Rows.box(row).createdHere)
        assertEquals(false, Rows.box(linkedMapOf<String, Any?>("id" to "B", "name" to "ص", "created_at" to 1L, "created_here" to "0")).createdHere)
        assertEquals(true, Rows.box(linkedMapOf<String, Any?>("id" to "B", "name" to "ص", "created_at" to 1L, "created_here" to "1")).createdHere)
    }

    /**
     * Leaving deletes the box row, so a rejoin by code reads as joined again. Pinned rather than hidden: the days survive a leave
     * (the case above), so a book that has handed any day off is still known, and the only book that sees the line after a rejoin is
     * one that made a box, never sent a day, left, and came back to it.
     */
    @Test fun leavingAndRejoiningReadsAsJoined() {
        repo.ensureBox("BOX23456", "صندوق", createdHere = true)
        assertTrue(repo.boxCreatedHere("BOX23456"))
        repo.deleteBox("BOX23456")
        repo.ensureBox("BOX23456", "صندوق")
        assertFalse("the row is gone after leaving, so the answer goes with it", repo.boxCreatedHere("BOX23456"))
    }

    /** The settings import: a box's key is dropped only after every one of its days is written. */
    @Test fun theImportDropsAKeyOnlyAfterEveryDayIsWritten() {
        val forgotten = mutableListOf<String>()
        val written = mutableListOf<String>()
        val moved = BoxSentDaysImport.run(
            byBox = mapOf("BOX1" to setOf("2026-12-09", "2026-12-10"), "BOX2" to setOf("2026-12-11")),
            markDay = { box, day -> written += box + "/" + day },
            forget = { box -> forgotten += box },
        )
        assertEquals(3, moved)
        assertEquals(listOf("BOX1", "BOX2"), forgotten)
        assertEquals(3, written.size)
    }

    /** A write that throws keeps the key, so the next start tries again instead of losing the record. */
    @Test fun theImportKeepsTheKeyWhenAWriteThrows() {
        val forgotten = mutableListOf<String>()
        val moved = BoxSentDaysImport.run(
            byBox = mapOf("BOX1" to setOf("2026-12-09", "2026-12-10")),
            markDay = { _, day -> if (day == "2026-12-10") throw IllegalStateException("disk full") },
            forget = { box -> forgotten += box },
        )
        assertEquals(0, moved)
        assertTrue("the key was dropped even though a day was not written", forgotten.isEmpty())
    }

    /**
     * The 6 -> 7 step on a v6-shaped database built from the committed schema file: the table is created, and every row a merchant
     * already had is untouched. This tests the migration's own step; Room's open-time validation is covered by the schema file being
     * the one Room generated for 7.
     */
    @Test fun theMigrationOnlyAddsTheTable() {
        val file = ctx.getDatabasePath("mig6.db")
        file.parentFile?.mkdirs()
        file.delete()
        val helper = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null)
        // The v6 shape, straight out of the schema Room wrote for version 6: every table and index it declares, with the table name
        // substituted where the schema puts a placeholder.
        val schema = org.json.JSONObject(java.io.File("schemas/app.qayyid.database.QayyidDatabase/6.json").readText())
        val entities = schema.getJSONObject("database").getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            val table = e.getString("tableName")
            helper.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
            val idx = e.optJSONArray("indices") ?: continue
            for (j in 0 until idx.length()) helper.execSQL(idx.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
        }
        helper.execSQL("PRAGMA user_version = 6")
        helper.execSQL("INSERT INTO box (id, name, created_at) VALUES ('BOX23456', 'صندوق', 5)")
        helper.close()

        val open = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null)
        QayyidDatabase.MIGRATION_6_7.migrate(androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()
            .create(androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(file.absolutePath).callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(7) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {}
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, old: Int, new: Int) {}
                }).build()).writableDatabase)
        val after = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null)
        after.rawQuery("SELECT COUNT(*) FROM box_sent_day", null).use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        after.rawQuery("SELECT name FROM box WHERE id = 'BOX23456'", null).use { it.moveToFirst(); assertEquals("صندوق", it.getString(0)) }
        after.close(); open.close()
    }
}
