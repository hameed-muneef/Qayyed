package app.qayyid.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.qayyid.database.AuditChain
import app.qayyid.database.QayyidDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The 4 -> 5 migration, run against a real version 4 database file: the edit log gains the merchant's reason.
 *
 * The safety claim being tested is that nothing existing moves. An audit row written under v4 (hash computed the v4
 * way, no reason) must survive with reason null and still verify against its stored hash, because the reason is
 * hashed only when it is present; and a new row must be able to carry one. Room validates every table and column on
 * open, so a wrong type fails here rather than on the owner's phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationV4ToV5Test {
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
        """CREATE TABLE IF NOT EXISTS `audit_log` (`seq` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, `actor` TEXT NOT NULL, `action` TEXT NOT NULL, `entity_type` TEXT NOT NULL, `entity_id` TEXT NOT NULL, `before_json` TEXT, `after_json` TEXT, `prev_hash` BLOB NOT NULL, `hash` BLOB NOT NULL)""",
        """CREATE INDEX IF NOT EXISTS `index_audit_log_entity_type_entity_id` ON `audit_log` (`entity_type`, `entity_id`)""",
        """CREATE TABLE IF NOT EXISTS `fx_rate` (`code` TEXT NOT NULL, `scaled_rate` INTEGER NOT NULL, `rate_date` TEXT NOT NULL, PRIMARY KEY(`code`))""",
    )

    @Test fun migrationKeepsTheAuditChainAndAddsAnEmptyReason() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-v4-v5.db"
        ctx.deleteDatabase(name)
        val file = ctx.getDatabasePath(name)
        file.parentFile?.mkdirs()
        val raw = SQLiteDatabase.openOrCreateDatabase(file, null)
        v4Schema.forEach { raw.execSQL(it) }
        raw.execSQL("INSERT INTO business(id, name, country, created_at, default_currency, fx_base) VALUES(1, 'Shop', 'YE', 1, '', '')")
        raw.execSQL("INSERT INTO currency(code, minor_exponent, display_decimals, enabled) VALUES('YER', 0, 0, 1)")
        raw.execSQL("INSERT INTO party(id, name, phone, is_customer, is_supplier, created_at, archived_at) VALUES('p1', 'Salem', NULL, 1, 0, 1, NULL)")

        // An audit row exactly as v4 wrote it: hash = the v4 chain over the eight fields, no reason anywhere.
        val prev = AuditChain.GENESIS
        val h = AuditChain.hash(prev, 1L, "merchant", "party.create", "party", "p1", null, "{\"name\":\"Salem\"}")
        val ins = raw.compileStatement("INSERT INTO audit_log(at, actor, action, entity_type, entity_id, before_json, after_json, prev_hash, hash) VALUES(?,?,?,?,?,?,?,?,?)")
        ins.bindLong(1, 1L); ins.bindString(2, "merchant"); ins.bindString(3, "party.create")
        ins.bindString(4, "party"); ins.bindString(5, "p1"); ins.bindNull(6); ins.bindString(7, "{\"name\":\"Salem\"}")
        ins.bindBlob(8, prev); ins.bindBlob(9, h); ins.executeInsert()
        raw.execSQL("PRAGMA user_version = 4")
        raw.close()

        val db = Room.databaseBuilder(ctx, QayyidDatabase::class.java, name)
            .allowMainThreadQueries()
            .addMigrations(QayyidDatabase.MIGRATION_1_2, QayyidDatabase.MIGRATION_2_3, QayyidDatabase.MIGRATION_3_4, QayyidDatabase.MIGRATION_4_5, QayyidDatabase.MIGRATION_5_6, QayyidDatabase.MIGRATION_6_7)
            .build()
        try {
            val dao = db.ledgerDao()
            val rows = dao.auditAll()
            assertEquals(1, rows.size)
            assertNull(rows[0].reason)                                  // an old row gains nothing
            assertNull(AuditChain.firstBroken(rows))                    // and still verifies: nothing was rewritten
            assertEquals("Salem", dao.party("p1")!!.name)

            // The new column is writable, and a row that carries a reason keeps the chain intact.
            val h2 = AuditChain.hash(rows[0].hash, 2L, "merchant", "party.edit", "party", "p1", "{\"name\":\"Salem\"}", "{\"name\":\"Salem A\"}", "typo in the name")
            val ins2 = db.openHelper.writableDatabase.compileStatement("INSERT INTO audit_log(at, actor, action, entity_type, entity_id, before_json, after_json, reason, prev_hash, hash) VALUES(?,?,?,?,?,?,?,?,?,?)")
            ins2.bindLong(1, 2L); ins2.bindString(2, "merchant"); ins2.bindString(3, "party.edit")
            ins2.bindString(4, "party"); ins2.bindString(5, "p1"); ins2.bindString(6, "{\"name\":\"Salem\"}")
            ins2.bindString(7, "{\"name\":\"Salem A\"}"); ins2.bindString(8, "typo in the name")
            ins2.bindBlob(9, rows[0].hash); ins2.bindBlob(10, h2); ins2.executeInsert()

            val after = dao.auditAll()
            assertEquals(2, after.size)
            assertEquals("typo in the name", after[1].reason)
            assertNull(AuditChain.firstBroken(after))
            assertEquals(2, dao.auditRecent(10).size)
        } finally { db.close() }
    }
}
