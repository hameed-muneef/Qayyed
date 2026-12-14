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
 * The 1 -> 2 migration, run against a real version 1 database file.
 *
 * Version 1 stored the write-time FIFO spread of every payment as allocation rows, so a payment's placement was frozen
 * to the debt order of the day it was written. Version 2 voids every one of those rows and reads an automatic payment
 * as FIFO over the debts as they stand now. This test builds a v1 file exactly as the shipped schema made it, puts a
 * debt and a payment with a stored row in it, and opens it with the v2 database: the row must come back voided and
 * marked auto, the debt must come back unallocated, and the payment must read as automatic.
 *
 * It also proves Room accepts the migrated schema: Room validates every table and column on open, so a column type or
 * default that does not match the entity fails here rather than on the owner's phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationV1ToV2Test {
    /** The version 1 schema, verbatim from core/database/schemas/.../1.json. */
    private val v1Schema = listOf(
        """CREATE TABLE IF NOT EXISTS `business` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, `country` TEXT NOT NULL, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`))""",
        """CREATE TABLE IF NOT EXISTS `currency` (`code` TEXT NOT NULL, `minor_exponent` INTEGER NOT NULL, `display_decimals` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, PRIMARY KEY(`code`))""",
        """CREATE TABLE IF NOT EXISTS `party` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `phone` TEXT, `is_customer` INTEGER NOT NULL, `is_supplier` INTEGER NOT NULL, `archived_at` INTEGER, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`))""",
        """CREATE TABLE IF NOT EXISTS `ledger_entry` (`id` TEXT NOT NULL, `reference` TEXT NOT NULL, `type` TEXT NOT NULL, `party_id` TEXT NOT NULL, `side` TEXT NOT NULL, `currency` TEXT NOT NULL, `amount_minor` INTEGER NOT NULL, `effect_minor` INTEGER NOT NULL, `entry_date` TEXT NOT NULL, `due_date` TEXT, `description` TEXT, `created_at` INTEGER NOT NULL, `reverses_entry_id` TEXT, `correction_of_id` TEXT, `actor` TEXT NOT NULL, PRIMARY KEY(`id`))""",
        """CREATE UNIQUE INDEX IF NOT EXISTS `index_ledger_entry_reference` ON `ledger_entry` (`reference`)""",
        """CREATE UNIQUE INDEX IF NOT EXISTS `index_ledger_entry_reverses_entry_id` ON `ledger_entry` (`reverses_entry_id`)""",
        """CREATE INDEX IF NOT EXISTS `index_ledger_entry_party_id_side_currency_entry_date` ON `ledger_entry` (`party_id`, `side`, `currency`, `entry_date`)""",
        """CREATE INDEX IF NOT EXISTS `index_ledger_entry_entry_date` ON `ledger_entry` (`entry_date`)""",
        """CREATE TABLE IF NOT EXISTS `payment_allocation` (`id` TEXT NOT NULL, `payment_entry_id` TEXT NOT NULL, `debt_entry_id` TEXT NOT NULL, `amount_minor` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `voided_at` INTEGER, PRIMARY KEY(`id`))""",
        """CREATE INDEX IF NOT EXISTS `index_payment_allocation_payment_entry_id` ON `payment_allocation` (`payment_entry_id`)""",
        """CREATE INDEX IF NOT EXISTS `index_payment_allocation_debt_entry_id` ON `payment_allocation` (`debt_entry_id`)""",
        """CREATE TABLE IF NOT EXISTS `reference_counter` (`kind` TEXT NOT NULL, `next_value` INTEGER NOT NULL, PRIMARY KEY(`kind`))""",
        """CREATE TABLE IF NOT EXISTS `audit_log` (`seq` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, `actor` TEXT NOT NULL, `action` TEXT NOT NULL, `entity_type` TEXT NOT NULL, `entity_id` TEXT NOT NULL, `before_json` TEXT, `after_json` TEXT, `prev_hash` BLOB NOT NULL, `hash` BLOB NOT NULL)""",
        """CREATE INDEX IF NOT EXISTS `index_audit_log_entity_type_entity_id` ON `audit_log` (`entity_type`, `entity_id`)""",
    )

    @Test fun migrationVoidsStoredRowsAndLeavesAnAutomaticPayment() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-v1-v2.db"
        ctx.deleteDatabase(name)
        val file = ctx.getDatabasePath(name)
        file.parentFile?.mkdirs()
        val raw = SQLiteDatabase.openOrCreateDatabase(file, null)
        v1Schema.forEach { raw.execSQL(it) }
        raw.execSQL("INSERT INTO business(id, name, country, created_at) VALUES(1, 'Shop', 'YE', 1)")
        raw.execSQL("INSERT INTO currency(code, minor_exponent, display_decimals, enabled) VALUES('YER', 0, 0, 1)")
        raw.execSQL("INSERT INTO party(id, name, phone, is_customer, is_supplier, created_at, archived_at) VALUES('p1', 'Salem', NULL, 1, 0, 1, NULL)")
        raw.execSQL("INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor) VALUES('d1', 'D-1', 'DEBT', 'p1', 'RECEIVABLE', 'YER', 8000000, 8000000, '2026-11-25', NULL, NULL, 10, NULL, NULL, 'merchant')")
        raw.execSQL("INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor) VALUES('y1', 'P-1', 'PAYMENT', 'p1', 'RECEIVABLE', 'YER', 2000000, -2000000, '2026-11-28', NULL, NULL, 20, NULL, NULL, 'merchant')")
        raw.execSQL("INSERT INTO payment_allocation(id, payment_entry_id, debt_entry_id, amount_minor, created_at, voided_at) VALUES('a1', 'y1', 'd1', 2000000, 20, NULL)")
        raw.execSQL("PRAGMA user_version = 1")
        raw.close()

        val db = Room.databaseBuilder(ctx, QayyidDatabase::class.java, name)
            .allowMainThreadQueries()
            // The full path: a v1 book upgrades through 2 (allocation origin) and 3 (the two currency columns and fx_rate),
            // so this test also proves the 2 to 3 step runs on a real old file rather than only on a fresh install.
            .addMigrations(QayyidDatabase.MIGRATION_1_2, QayyidDatabase.MIGRATION_2_3, QayyidDatabase.MIGRATION_3_4, QayyidDatabase.MIGRATION_4_5, QayyidDatabase.MIGRATION_5_6, QayyidDatabase.MIGRATION_6_7)
            .build()
        try {
            val dao = db.ledgerDao()
            val row = dao.allAllocations().single()
            assertEquals("auto", row.origin)
            assertNotNull("the old automatic row must be voided", row.voidedAt)
            assertEquals(0L, dao.allocatedToDebt("d1"))

            // and the book now reads the payment as automatic: the whole 2,000,000 spreads over the debt at read time
            val store = Store(db, Mode.BUSINESS)
            val open = store.snapshot().openDebts("p1", app.qayyid.domain.Side.RECEIVABLE, "YER")
            // openDebts pairs the entry DATE with what is still open
            assertEquals(listOf("2026-11-25" to 6_000_000L), open)
        } finally {
            db.close()
            ctx.deleteDatabase(name)
        }
    }
}
