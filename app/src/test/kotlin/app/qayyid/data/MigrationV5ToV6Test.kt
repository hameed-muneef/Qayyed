package app.qayyid.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.qayyid.database.AuditChain
import app.qayyid.database.BoxEntity
import app.qayyid.database.QayyidDatabase
import app.qayyid.database.SharedOpEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The 5 -> 6 migration, run against a real version 5 database file: the shared-box tables arrive.
 *
 * The safety claim is that nothing existing moves. The v5 file has a book with a customer, a debt and an audit row;
 * after opening at v6 every row must read exactly as it did, the audit chain must still verify, and the two new tables
 * must be usable. Room validates every table and column on open, so a wrong type or a missing index fails here rather
 * than on a merchant's phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationV5ToV6Test {
    /** The version 4 schema: v3 plus ledger_entry.purpose from the wallet patch. */
    private val v4Schema = listOf(
        """CREATE TABLE IF NOT EXISTS `business` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, `country` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `default_currency` TEXT NOT NULL, `fx_base` TEXT NOT NULL, PRIMARY KEY(`id`))""",
        """CREATE TABLE IF NOT EXISTS `currency` (`code` TEXT NOT NULL, `minor_exponent` INTEGER NOT NULL, `display_decimals` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, PRIMARY KEY(`code`))""",
        """CREATE TABLE IF NOT EXISTS `party` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `phone` TEXT, `is_customer` INTEGER NOT NULL, `is_supplier` INTEGER NOT NULL, `archived_at` INTEGER, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`))""",
        """CREATE TABLE IF NOT EXISTS `ledger_entry` (`id` TEXT NOT NULL, `reference` TEXT NOT NULL, `type` TEXT NOT NULL, `party_id` TEXT NOT NULL, `side` TEXT NOT NULL, `currency` TEXT NOT NULL, `amount_minor` INTEGER NOT NULL, `effect_minor` INTEGER NOT NULL, `entry_date` TEXT NOT NULL, `due_date` TEXT, `description` TEXT, `created_at` INTEGER NOT NULL, `reverses_entry_id` TEXT, `correction_of_id` TEXT, `actor` TEXT NOT NULL, `purpose` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`id`))""",
        """CREATE UNIQUE INDEX IF NOT EXISTS `index_ledger_entry_reference` ON `ledger_entry` (`reference`)""",
        """CREATE UNIQUE INDEX IF NOT EXISTS `index_ledger_entry_reverses_entry_id` ON `ledger_entry` (`reverses_entry_id`)""",
        """CREATE INDEX IF NOT EXISTS `index_ledger_entry_party_id_side_currency_entry_date` ON `ledger_entry` (`party_id`, `side`, `currency`, `entry_date`)""",
        """CREATE INDEX IF NOT EXISTS `index_ledger_entry_entry_date` ON `ledger_entry` (`entry_date`)""",
        """CREATE TABLE IF NOT EXISTS `payment_allocation` (`id` TEXT NOT NULL, `payment_entry_id` TEXT NOT NULL, `debt_entry_id` TEXT NOT NULL, `amount_minor` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `voided_at` INTEGER, `origin` TEXT NOT NULL DEFAULT 'manual', PRIMARY KEY(`id`))""",
        """CREATE INDEX IF NOT EXISTS `index_payment_allocation_payment_entry_id` ON `payment_allocation` (`payment_entry_id`)""",
        """CREATE INDEX IF NOT EXISTS `index_payment_allocation_debt_entry_id` ON `payment_allocation` (`debt_entry_id`)""",
        """CREATE TABLE IF NOT EXISTS `reference_counter` (`kind` TEXT NOT NULL, `next_value` INTEGER NOT NULL, PRIMARY KEY(`kind`))""",
        """CREATE TABLE IF NOT EXISTS `audit_log` (`seq` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, `actor` TEXT NOT NULL, `action` TEXT NOT NULL, `entity_type` TEXT NOT NULL, `entity_id` TEXT NOT NULL, `before_json` TEXT, `after_json` TEXT, `reason` TEXT, `prev_hash` BLOB NOT NULL, `hash` BLOB NOT NULL)""",
        """CREATE INDEX IF NOT EXISTS `index_audit_log_entity_type_entity_id` ON `audit_log` (`entity_type`, `entity_id`)""",
        """CREATE TABLE IF NOT EXISTS `fx_rate` (`code` TEXT NOT NULL, `scaled_rate` INTEGER NOT NULL, `rate_date` TEXT NOT NULL, PRIMARY KEY(`code`))""",
    )

    @Test fun migrationKeepsTheAuditChainAndAddsAnEmptyReason() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-v5-v6.db"
        ctx.deleteDatabase(name)
        val file = ctx.getDatabasePath(name)
        file.parentFile?.mkdirs()
        val raw = SQLiteDatabase.openOrCreateDatabase(file, null)
        v4Schema.forEach { raw.execSQL(it) }
        raw.execSQL("INSERT INTO business(id, name, country, created_at, default_currency, fx_base) VALUES(1, 'Shop', 'YE', 1, '', '')")
        raw.execSQL("INSERT INTO currency(code, minor_exponent, display_decimals, enabled) VALUES('YER', 0, 0, 1)")
        raw.execSQL("INSERT INTO party(id, name, phone, is_customer, is_supplier, created_at, archived_at) VALUES('p1', 'Salem', NULL, 1, 0, 1, NULL)")
        // One debt, so the test can prove that a row written before the box tables still reads exactly as it did.
        raw.execSQL("INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor) " +
            "VALUES('d1', 'D-000001', 'DEBT', 'p1', 'RECEIVABLE', 'YER', 8000000, 8000000, '2026-01-01', NULL, NULL, 1, NULL, NULL, 'merchant')")

        // An audit row exactly as v4 wrote it: hash = the v4 chain over the eight fields, no reason anywhere.
        val prev = AuditChain.GENESIS
        val h = AuditChain.hash(prev, 1L, "merchant", "party.create", "party", "p1", null, "{\"name\":\"Salem\"}")
        val ins = raw.compileStatement("INSERT INTO audit_log(at, actor, action, entity_type, entity_id, before_json, after_json, prev_hash, hash) VALUES(?,?,?,?,?,?,?,?,?)")
        ins.bindLong(1, 1L); ins.bindString(2, "merchant"); ins.bindString(3, "party.create")
        ins.bindString(4, "party"); ins.bindString(5, "p1"); ins.bindNull(6); ins.bindString(7, "{\"name\":\"Salem\"}")
        ins.bindBlob(8, prev); ins.bindBlob(9, h); ins.executeInsert()
        raw.execSQL("PRAGMA user_version = 5")
        raw.close()

        val db = Room.databaseBuilder(ctx, QayyidDatabase::class.java, name)
            .allowMainThreadQueries()
            .addMigrations(QayyidDatabase.MIGRATION_1_2, QayyidDatabase.MIGRATION_2_3, QayyidDatabase.MIGRATION_3_4, QayyidDatabase.MIGRATION_4_5, QayyidDatabase.MIGRATION_5_6, QayyidDatabase.MIGRATION_6_7)
            .build()
        try {
            val dao = db.ledgerDao()
            // Nothing existing moved.
            assertEquals("Salem", dao.party("p1")!!.name)
            assertEquals(8_000_000L, dao.entry("d1")!!.amountMinor)
            val rows = dao.auditAll()
            assertEquals(1, rows.size)
            assertNull(rows[0].reason)
            assertNull(AuditChain.firstBroken(rows))

            // The new tables arrive empty and usable.
            assertTrue(dao.boxes().isEmpty())
            dao.insertBox(BoxEntity("box-1", "الصندوق", 100L))
            assertEquals("الصندوق", dao.box("box-1")!!.name)
            dao.insertSharedOp(SharedOpEntity("d1", "box-1", "dev-a", "هاتف سالم", 10L, 20L, "merchant"))
            val meta = dao.sharedOp("d1")!!
            assertEquals("box-1", meta.boxId)
            assertEquals(20L, meta.updatedAt)
            assertEquals(1, dao.sharedOps("box-1").size)
            assertEquals(1, dao.sharedOpsBetween("box-1", 0L, 100L).size)
            assertEquals(0, dao.sharedOpsBetween("box-1", 21L, 100L).size)
        } finally { db.close() }
    }
}
