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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A book made by the first released schema, opened by this build: the whole chain 1 -> 2 -> 3 -> 4 -> 5 -> 6 in one
 * open, which is what happens on a merchant's phone when the update lands.
 *
 * The per-step tests (MigrationV1ToV2Test, MigrationV2ToV3Test, MigrationV3ToV4Test, MigrationV4ToV5Test,
 * MigrationV5ToV6Test) each prove one step from a file that already looks like its predecessor. None of them proves the
 * chain: that a book nobody has touched since version 1 keeps its entries, its references, its counters and its audit
 * trail, and comes out with everything the current build expects. That is the case this file covers.
 *
 * The fixture is the version 1 schema exactly as Room exported it (schemas/.../1.json), holding one shop, one currency,
 * one customer, one debt, one payment on it, the allocation row version 1 wrote for that payment, both reference
 * counters and one audit row.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationOldBookOpensAtCurrentTest {
    /** The version 1 schema, verbatim from 1.json. */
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

    @Test fun aVersion1BookKeepsItsRowsReferencesAndTrailAndGainsEverythingNew() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-v1-to-current.db"
        ctx.deleteDatabase(name)
        val file = ctx.getDatabasePath(name)
        file.parentFile?.mkdirs()
        val raw = SQLiteDatabase.openOrCreateDatabase(file, null)
        v1Schema.forEach { raw.execSQL(it) }
        raw.execSQL("INSERT INTO business(id, name, country, created_at) VALUES(1, 'متجر الحاج', 'YE', 1)")
        raw.execSQL("INSERT INTO currency(code, minor_exponent, display_decimals, enabled) VALUES('YER', 0, 0, 1)")
        raw.execSQL("INSERT INTO currency(code, minor_exponent, display_decimals, enabled) VALUES('USD', 2, 2, 1)")
        raw.execSQL("INSERT INTO party(id, name, phone, is_customer, is_supplier, created_at, archived_at) VALUES('p1', 'سالم', '+967111222333', 1, 0, 1, NULL)")
        raw.execSQL("INSERT INTO party(id, name, phone, is_customer, is_supplier, created_at, archived_at) VALUES('s1', 'المورد', NULL, 0, 1, 2, NULL)")
        raw.execSQL("INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor) " +
            "VALUES('d1', 'D-000001', 'DEBT', 'p1', 'RECEIVABLE', 'YER', 8000000, 8000000, '2026-01-01', NULL, 'بضاعة', 1, NULL, NULL, 'merchant')")
        raw.execSQL("INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor) " +
            "VALUES('d2', 'D-000002', 'DEBT', 's1', 'PAYABLE', 'USD', 25000, 25000, '2026-01-05', NULL, NULL, 2, NULL, NULL, 'merchant')")
        raw.execSQL("INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor) " +
            "VALUES('pay1', 'P-000001', 'PAYMENT', 'p1', 'RECEIVABLE', 'YER', 3000000, -3000000, '2026-01-02', NULL, NULL, 3, NULL, NULL, 'merchant')")
        // The row version 1 wrote for that payment: the write-time spread, which 1 -> 2 voids and names automatic.
        raw.execSQL("INSERT INTO payment_allocation(id, payment_entry_id, debt_entry_id, amount_minor, created_at, voided_at) VALUES('a1', 'pay1', 'd1', 3000000, 3, NULL)")
        raw.execSQL("INSERT INTO reference_counter(kind, next_value) VALUES('DEBT', 3)")
        raw.execSQL("INSERT INTO reference_counter(kind, next_value) VALUES('PAYMENT', 2)")

        val prev = AuditChain.GENESIS
        val h = AuditChain.hash(prev, 1L, "merchant", "party.create", "party", "p1", null, "{\"name\":\"Salem\"}")
        val ins = raw.compileStatement("INSERT INTO audit_log(at, actor, action, entity_type, entity_id, before_json, after_json, prev_hash, hash) VALUES(?,?,?,?,?,?,?,?,?)")
        ins.bindLong(1, 1L); ins.bindString(2, "merchant"); ins.bindString(3, "party.create")
        ins.bindString(4, "party"); ins.bindString(5, "p1"); ins.bindNull(6); ins.bindString(7, "{\"name\":\"Salem\"}")
        ins.bindBlob(8, prev); ins.bindBlob(9, h); ins.executeInsert()
        raw.execSQL("PRAGMA user_version = 1")
        raw.close()

        val db = Room.databaseBuilder(ctx, QayyidDatabase::class.java, name)
            .allowMainThreadQueries()
            .addMigrations(QayyidDatabase.MIGRATION_1_2, QayyidDatabase.MIGRATION_2_3, QayyidDatabase.MIGRATION_3_4, QayyidDatabase.MIGRATION_4_5, QayyidDatabase.MIGRATION_5_6, QayyidDatabase.MIGRATION_6_7)
            .build()
        try {
            val sql = db.openHelper.writableDatabase
            fun text(q: String): String? = sql.query(q).use { if (it.moveToFirst()) it.getString(0) else null }
            fun number(q: String): Long = sql.query(q).use { it.moveToFirst(); it.getLong(0) }

            // Every entry is still there, with the reference it was given and the amount it was written with.
            assertEquals("the book keeps both debts and the payment", 3L, number("SELECT COUNT(*) FROM ledger_entry"))
            assertEquals("D-000001", text("SELECT reference FROM ledger_entry WHERE id='d1'"))
            assertEquals("D-000002", text("SELECT reference FROM ledger_entry WHERE id='d2'"))
            assertEquals("P-000001", text("SELECT reference FROM ledger_entry WHERE id='pay1'"))
            assertEquals(8000000L, number("SELECT amount_minor FROM ledger_entry WHERE id='d1'"))
            assertEquals(25000L, number("SELECT amount_minor FROM ledger_entry WHERE id='d2'"))
            assertEquals(-3000000L, number("SELECT effect_minor FROM ledger_entry WHERE id='pay1'"))
            assertEquals("USD", text("SELECT currency FROM ledger_entry WHERE id='d2'"))
            assertEquals("2026-01-01", text("SELECT entry_date FROM ledger_entry WHERE id='d1'"))

            // Both parties, their roles and their phone numbers survive.
            assertEquals("سالم", text("SELECT name FROM party WHERE id='p1'"))
            assertEquals("+967111222333", text("SELECT phone FROM party WHERE id='p1'"))
            assertEquals(1L, number("SELECT is_supplier FROM party WHERE id='s1'"))

            // The reference counters keep counting from where the old build left them, so no reference repeats.
            assertEquals(3L, number("SELECT next_value FROM reference_counter WHERE kind='DEBT'"))
            assertEquals(2L, number("SELECT next_value FROM reference_counter WHERE kind='PAYMENT'"))

            // 1 -> 2: the stored spread is voided and named automatic, never silently kept as a hand placement.
            assertEquals("auto", text("SELECT origin FROM payment_allocation WHERE id='a1'"))
            assertEquals(3000000L, number("SELECT amount_minor FROM payment_allocation WHERE id='a1'"))
            assertEquals(1L, number("SELECT COUNT(*) FROM payment_allocation WHERE id='a1' AND voided_at IS NOT NULL"))

            // 2 -> 3: the book's own currency settings arrive empty and the rate table is there to fill.
            assertEquals("", text("SELECT default_currency FROM business WHERE id=1"))
            assertEquals("", text("SELECT fx_base FROM business WHERE id=1"))
            assertEquals(0L, number("SELECT COUNT(*) FROM fx_rate"))

            // 3 -> 4: the purpose column arrives empty on every existing row.
            assertEquals("", text("SELECT purpose FROM ledger_entry WHERE id='d1'"))
            assertEquals("", text("SELECT purpose FROM ledger_entry WHERE id='pay1'"))

            // 4 -> 5: the audit trail still verifies and no existing row gained a reason.
            val rows = db.ledgerDao().auditAll()
            assertEquals(1, rows.size)
            assertNull(rows[0].reason)
            assertNull("the audit chain still verifies after five migrations", AuditChain.firstBroken(rows))

            // 5 -> 6: the box tables exist and are usable, and no entry is in a box until the merchant makes one.
            assertTrue("no book is in a box by itself", db.ledgerDao().boxes().isEmpty())
            db.ledgerDao().insertBox(BoxEntity("box-1", "الصندوق", 100L))
            assertNotNull(db.ledgerDao().box("box-1"))
            db.ledgerDao().insertSharedOp(SharedOpEntity("d1", "box-1", "dev-a", "هاتف سالم", 10L, 20L, "merchant"))
            assertEquals("box-1", db.ledgerDao().sharedOp("d1")!!.boxId)
        } finally { db.close() }
    }
}
