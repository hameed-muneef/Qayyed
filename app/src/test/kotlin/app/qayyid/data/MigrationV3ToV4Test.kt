package app.qayyid.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.qayyid.database.QayyidDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The 3 -> 4 migration, run against a real version 3 database file: the wallet patch adds ledger_entry.purpose.
 *
 * A v3 book is built exactly as the shipped schema made it, with a debt, a payment and an audit row in it, and then
 * opened with the v4 database. Every existing row must survive untouched and read purpose = "" (an ordinary entry), the
 * new column must be writable, and Room must accept the migrated schema: Room validates every table and column on open,
 * so a wrong type or default fails here rather than on the owner's phone. Nothing in the ledger is rewritten by this
 * migration, which is the whole safety claim being tested.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationV3ToV4Test {
    /** The version 3 schema, verbatim from core/database/schemas/.../3.json. */
    private val v3Schema = listOf(
        """CREATE TABLE IF NOT EXISTS `business` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, `country` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `default_currency` TEXT NOT NULL, `fx_base` TEXT NOT NULL, PRIMARY KEY(`id`))""",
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
        """CREATE TABLE IF NOT EXISTS `fx_rate` (`code` TEXT NOT NULL, `scaled_rate` INTEGER NOT NULL, `rate_date` TEXT NOT NULL, PRIMARY KEY(`code`))""",
    )

    @Test fun migrationKeepsEveryRowAndAddsAnEmptyPurpose() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-v3-v4.db"
        ctx.deleteDatabase(name)
        val file = ctx.getDatabasePath(name)
        file.parentFile?.mkdirs()
        val raw = SQLiteDatabase.openOrCreateDatabase(file, null)
        v3Schema.forEach { raw.execSQL(it) }
        raw.execSQL("INSERT INTO business(id, name, country, created_at, default_currency, fx_base) VALUES(1, 'Shop', 'YE', 1, '', '')")
        raw.execSQL("INSERT INTO currency(code, minor_exponent, display_decimals, enabled) VALUES('YER', 0, 0, 1)")
        raw.execSQL("INSERT INTO party(id, name, phone, is_customer, is_supplier, created_at, archived_at) VALUES('p1', 'Salem', NULL, 1, 0, 1, NULL)")
        raw.execSQL("INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor) VALUES('d1', 'D-1', 'DEBT', 'p1', 'RECEIVABLE', 'YER', 8000000, 8000000, '2026-11-25', NULL, NULL, 10, NULL, NULL, 'merchant')")
        raw.execSQL("INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor) VALUES('y1', 'P-1', 'PAYMENT', 'p1', 'RECEIVABLE', 'YER', 2000000, -2000000, '2026-11-28', NULL, NULL, 20, NULL, NULL, 'merchant')")
        raw.execSQL("INSERT INTO audit_log(at, actor, action, entity_type, entity_id, before_json, after_json, prev_hash, hash) VALUES(1, 'merchant', 'party.create', 'party', 'p1', NULL, NULL, x'00', x'01')")
        raw.execSQL("PRAGMA user_version = 3")
        raw.close()

        val db = Room.databaseBuilder(ctx, QayyidDatabase::class.java, name)
            .allowMainThreadQueries()
            .addMigrations(QayyidDatabase.MIGRATION_1_2, QayyidDatabase.MIGRATION_2_3, QayyidDatabase.MIGRATION_3_4, QayyidDatabase.MIGRATION_4_5, QayyidDatabase.MIGRATION_5_6, QayyidDatabase.MIGRATION_6_7)
            .build()
        try {
            val dao = db.ledgerDao()
            val debt = dao.entry("d1")!!
            val payment = dao.entry("y1")!!
            assertEquals("", debt.purpose)                  // an ordinary entry keeps reading as ordinary
            assertEquals("", payment.purpose)
            assertEquals(8_000_000L, debt.amountMinor)      // nothing rewritten
            assertEquals(-2_000_000L, payment.effectMinor)
            assertEquals("Salem", dao.party("p1")!!.name)
            assertEquals(1, dao.auditAll().size)            // the audit chain is untouched
            assertEquals(6_000_000L, dao.balance("p1", "RECEIVABLE", "YER"))

            // The new column is writable and defaults to empty for anything that does not set it.
            db.openHelper.writableDatabase.execSQL("INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor, purpose) VALUES('w1', 'W-1', 'PAYMENT', 'p1', 'RECEIVABLE', 'YER', 1000000, -1000000, '2026-12-01', NULL, NULL, 30, NULL, NULL, 'merchant', 'wallet_deposit')")
            assertEquals("wallet_deposit", dao.entry("w1")!!.purpose)
            assertEquals(5_000_000L, dao.balance("p1", "RECEIVABLE", "YER"))
        } finally { db.close() }
    }
}
