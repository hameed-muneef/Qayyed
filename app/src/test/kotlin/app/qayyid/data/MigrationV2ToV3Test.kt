package app.qayyid.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.qayyid.database.AuditChain
import app.qayyid.database.QayyidDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The 2 -> 3 step, which had no test of its own: a version 2 book (the shape a merchant's phone held before the shared
 * box existed) opened by this build.
 *
 * 2 -> 3 adds the book's own currency settings to the business row and creates the fx_rate table. The safety claim is
 * that nothing existing moves: the two new columns arrive empty, which the read path treats as "the country currency",
 * and no row of the book is rewritten. Opening also runs 3 -> 4, 4 -> 5 and 5 -> 6, so the book that comes out has to
 * pass every later step as well, and Room validates every table and column on open: a wrong type or a missing index
 * fails here instead of on a phone.
 *
 * The fixture is the version 2 schema exactly as Room exported it
 * (core/database/schemas/app.qayyid.database.QayyidDatabase/2.json): version 1 plus payment_allocation.origin.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationV2ToV3Test {
    /** The version 2 schema, verbatim from 2.json. */
    private val v2Schema = listOf(
        """CREATE TABLE IF NOT EXISTS `business` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, `country` TEXT NOT NULL, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`))""",
        """CREATE TABLE IF NOT EXISTS `currency` (`code` TEXT NOT NULL, `minor_exponent` INTEGER NOT NULL, `display_decimals` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, PRIMARY KEY(`code`))""",
        """CREATE TABLE IF NOT EXISTS `party` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `phone` TEXT, `is_customer` INTEGER NOT NULL, `is_supplier` INTEGER NOT NULL, `archived_at` INTEGER, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`))""",
        """CREATE TABLE IF NOT EXISTS `ledger_entry` (`id` TEXT NOT NULL, `reference` TEXT NOT NULL, `type` TEXT NOT NULL, `party_id` TEXT NOT NULL, `side` TEXT NOT NULL, `currency` TEXT NOT NULL, `amount_minor` INTEGER NOT NULL, `effect_minor` INTEGER NOT NULL, `entry_date` TEXT NOT NULL, `due_date` TEXT, `description` TEXT, `created_at` INTEGER NOT NULL, `reverses_entry_id` TEXT, `correction_of_id` TEXT, `actor` TEXT NOT NULL, PRIMARY KEY(`id`))""",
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
    )

    @Test fun aVersion2BookOpensWithEmptyCurrencySettingsAndAnEmptyRateTable() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-v2-v3.db"
        ctx.deleteDatabase(name)
        val file = ctx.getDatabasePath(name)
        file.parentFile?.mkdirs()
        val raw = SQLiteDatabase.openOrCreateDatabase(file, null)
        v2Schema.forEach { raw.execSQL(it) }
        raw.execSQL("INSERT INTO business(id, name, country, created_at) VALUES(1, 'متجر', 'YE', 1)")
        raw.execSQL("INSERT INTO currency(code, minor_exponent, display_decimals, enabled) VALUES('YER', 0, 0, 1)")
        raw.execSQL("INSERT INTO party(id, name, phone, is_customer, is_supplier, created_at, archived_at) VALUES('p1', 'سالم', '+967111222333', 1, 0, 1, NULL)")
        raw.execSQL("INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor) " +
            "VALUES('d1', 'D-000001', 'DEBT', 'p1', 'RECEIVABLE', 'YER', 8000000, 8000000, '2026-01-01', NULL, 'بضاعة', 1, NULL, NULL, 'merchant')")
        raw.execSQL("INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor) " +
            "VALUES('pay1', 'P-000001', 'PAYMENT', 'p1', 'RECEIVABLE', 'YER', 3000000, -3000000, '2026-01-02', NULL, NULL, 2, NULL, NULL, 'merchant')")
        // A placement the merchant made by hand in version 2. No later step may touch it: only 1 -> 2 voided rows.
        raw.execSQL("INSERT INTO payment_allocation(id, payment_entry_id, debt_entry_id, amount_minor, created_at, voided_at, origin) " +
            "VALUES('a1', 'pay1', 'd1', 3000000, 3, NULL, 'manual')")
        raw.execSQL("INSERT INTO reference_counter(kind, next_value) VALUES('DEBT', 2)")
        raw.execSQL("INSERT INTO reference_counter(kind, next_value) VALUES('PAYMENT', 2)")

        val prev = AuditChain.GENESIS
        val h = AuditChain.hash(prev, 1L, "merchant", "party.create", "party", "p1", null, "{\"name\":\"سالم\"}")
        val ins = raw.compileStatement("INSERT INTO audit_log(at, actor, action, entity_type, entity_id, before_json, after_json, prev_hash, hash) VALUES(?,?,?,?,?,?,?,?,?)")
        ins.bindLong(1, 1L); ins.bindString(2, "merchant"); ins.bindString(3, "party.create")
        ins.bindString(4, "party"); ins.bindString(5, "p1"); ins.bindNull(6); ins.bindString(7, "{\"name\":\"سالم\"}")
        ins.bindBlob(8, prev); ins.bindBlob(9, h); ins.executeInsert()
        raw.execSQL("PRAGMA user_version = 2")
        raw.close()

        val db = Room.databaseBuilder(ctx, QayyidDatabase::class.java, name)
            .allowMainThreadQueries()
            .addMigrations(QayyidDatabase.MIGRATION_1_2, QayyidDatabase.MIGRATION_2_3, QayyidDatabase.MIGRATION_3_4, QayyidDatabase.MIGRATION_4_5, QayyidDatabase.MIGRATION_5_6, QayyidDatabase.MIGRATION_6_7)
            .build()
        try {
            val sql = db.openHelper.writableDatabase
            fun text(q: String): String? = sql.query(q).use { if (it.moveToFirst()) it.getString(0) else null }
            fun count(q: String): Long = sql.query(q).use { it.moveToFirst(); it.getLong(0) }

            // 2 -> 3: the two settings arrive empty, which reads as "the country currency" everywhere.
            assertEquals("", text("SELECT default_currency FROM business WHERE id=1"))
            assertEquals("", text("SELECT fx_base FROM business WHERE id=1"))
            assertEquals("the rate table starts empty", 0L, count("SELECT COUNT(*) FROM fx_rate"))
            sql.execSQL("INSERT INTO fx_rate(code, scaled_rate, rate_date) VALUES('USD', 530000, '2026-01-01')")
            assertEquals(530000L, count("SELECT scaled_rate FROM fx_rate WHERE code='USD'"))

            // Nothing existing moved.
            assertEquals("سالم", text("SELECT name FROM party WHERE id='p1'"))
            assertEquals("D-000001", text("SELECT reference FROM ledger_entry WHERE id='d1'"))
            assertEquals(8000000L, count("SELECT amount_minor FROM ledger_entry WHERE id='d1'"))
            assertEquals(3000000L, count("SELECT amount_minor FROM payment_allocation WHERE id='a1'"))
            assertEquals("manual", text("SELECT origin FROM payment_allocation WHERE id='a1'"))
            assertEquals("a hand-placed row is still live", "1", text("SELECT CASE WHEN voided_at IS NULL THEN '1' ELSE '0' END FROM payment_allocation WHERE id='a1'"))
            assertEquals(2L, count("SELECT next_value FROM reference_counter WHERE kind='DEBT'"))

            // The later steps in the same open: purpose arrives empty, reason stays null, the box tables arrive.
            assertEquals("", text("SELECT purpose FROM ledger_entry WHERE id='d1'"))
            assertEquals("", text("SELECT purpose FROM ledger_entry WHERE id='pay1'"))
            val rows = db.ledgerDao().auditAll()
            assertEquals(1, rows.size)
            assertNull(rows[0].reason)
            assertNull("the audit chain still verifies", AuditChain.firstBroken(rows))
            assertTrue(db.ledgerDao().boxes().isEmpty())
        } finally { db.close() }
    }
}
