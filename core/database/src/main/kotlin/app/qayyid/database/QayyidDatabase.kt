package app.qayyid.database

import androidx.room.Database
import androidx.room.migration.Migration
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The Room schema version. The @Database annotation and the backup header both read this one constant, so the file can
 * no longer say a version the database is not. Raise it here with the migration and the new schemas/N.json.
 */
const val DB_SCHEMA_VERSION = 8

@Database(
    entities = [
        BusinessEntity::class, CurrencyEntity::class, PartyEntity::class, LedgerEntryEntity::class,
        AllocationEntity::class, ReferenceCounterEntity::class, AuditEntity::class, FxRateEntity::class,
        BoxEntity::class, SharedOpEntity::class, BoxSentDayEntity::class,
    ],
    version = DB_SCHEMA_VERSION,
    exportSchema = true,
)
abstract class QayyidDatabase : RoomDatabase() {
    abstract fun ledgerDao(): LedgerDao

    companion object {
        /**
         * 1 -> 2 adds payment_allocation.origin and voids every stored allocation row.
         *
         * Before this version the payment screen spread each payment over the debts as they stood at write time and
         * stored that spread as rows. Rows then meant "stored", not "the merchant said so", so a debt added later with
         * an earlier date found the money already spent on a younger debt: a 120-day debt stayed open while a 6-day one
         * was paid. From 2 on, an automatic payment stores nothing and spreads FIFO at read time, and a row means the
         * merchant placed that money by hand.
         *
         * Every row that exists at migration time was written by that old automatic spread (the manual screen shipped
         * in the same unreleased batch, and the owner confirmed he never used it), so the migration voids them all
         * rather than guessing per row. Reads then treat each payment as automatic, which is what it was.
         */
        /**
         * 2 -> 3 adds the book's own currency settings: business.default_currency, business.fx_base, and the fx_rate table.
         *
         * Why the columns ride on the business row rather than in a new backup record: the backup already writes one
         * business record, and an older build reading a newer file ignores keys it does not know, while a build that
         * knows them reads an empty value as "the country currency". So an existing backup restores with exactly the
         * behaviour it had. A new record type would have needed a format bump of its own, because restoreInto refuses a
         * record type it does not know; the fx_rate records below are what actually take the container to version 4.
         *
         * The rates are display-only and never touch the ledger. The table starts empty here, and the app moves any rate
         * still sitting in SharedPreferences into it exactly once at startup
         * (LedgerRepository.importFxIfEmpty), because a migration cannot read SharedPreferences.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE business ADD COLUMN default_currency TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE business ADD COLUMN fx_base TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS fx_rate (" +
                        "code TEXT NOT NULL PRIMARY KEY, " +
                        "scaled_rate INTEGER NOT NULL, " +
                        "rate_date TEXT NOT NULL)"
                )
            }
        }

        /**
         * 3 -> 4 adds ledger_entry.purpose: "" for ordinary rows, "wallet_deposit" for a payment the merchant placed in
         * a customer's prepaid wallet. Additive with a default, so every existing row reads exactly as before. The
         * backup carries the field on the ledger_entry record with no container bump: older readers ignore the unknown
         * key, and a missing key reads as "". The balance rule never reads this column; it is display and audit only.
         */
        /**
         * v5 adds the merchant's reason to an audit row. Nullable with no default: every existing row stays exactly as
         * it was, its hash still verifies (the reason is hashed only when present), and nothing is rewritten.
         */
        /**
         * v6 adds the shared-box tables: the box itself and the per-operation metadata the shared file needs. Two new
         * tables and nothing else: no existing table is altered, so every row a merchant already has reads exactly as
         * before and no book is in a box until the merchant makes one.
         */
        /**
         * 6 -> 7 adds box_sent_day: the days this book already handed to a box, which used to live in this phone's settings.
         *
         * New table and nothing else: no existing table is altered, so every row a merchant already has reads exactly as before, and a
         * book that never joined a box simply has an empty table. The old settings keys are moved into it by the app at startup, because
         * a migration cannot read SharedPreferences (the same reason the fx rates are moved there, see MIGRATION_2_3).
         */
        /**
         * 7 -> 8 adds box.created_here: whether THIS book made the box, or joined one by code.
         *
         * It exists so the screen can tell a box whose history is known from one that was joined without a restore, and the line that
         * says the prior history is unknown stops appearing on a box the person made himself (Fateh, 14 Dec 2026). Additive with a
         * default: a box a book already holds reads as joined, which is the answer that shows the line, never the one that hides it.
         */
        val MIGRATION_7_8: Migration = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE box ADD COLUMN created_here INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_6_7: Migration = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `box_sent_day` (`box_id` TEXT NOT NULL, `day` TEXT NOT NULL, PRIMARY KEY(`box_id`, `day`))")
            }
        }

        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `box` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `shared_op` (`entry_id` TEXT NOT NULL, `box_id` TEXT NOT NULL, `device_id` TEXT NOT NULL, `device_name` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `actor` TEXT NOT NULL, PRIMARY KEY(`entry_id`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_shared_op_box_id_updated_at` ON `shared_op` (`box_id`, `updated_at`)")
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE audit_log ADD COLUMN reason TEXT")
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE ledger_entry ADD COLUMN purpose TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE payment_allocation ADD COLUMN origin TEXT NOT NULL DEFAULT 'manual'")
                // Name what is being removed, then void it. Two statements so the alloc_only_void trigger is satisfied:
                // it only allows voided_at to change, and origin is not one of the columns it guards.
                //
                // Why voiding every live row is safe, not just what it does: no released build ever wrote a row that
                // carries a merchant's own instruction. The distribution screen shipped in one unreleased build that
                // went to the owner's phone only, and he confirmed he never opened it. So every row this migration
                // meets came from the old automatic writer, whose spread was recomputed on read anyway; voiding those
                // rows restores the rule instead of discarding anyone's choice. If a build with that screen had
                // reached a merchant, this migration would be destroying manual placements and would have to keep
                // them instead. Both statements run inside the migration's transaction, so a failure leaves the table
                // exactly as it was.
                db.execSQL("UPDATE payment_allocation SET origin = 'auto' WHERE voided_at IS NULL")
                db.execSQL("UPDATE payment_allocation SET voided_at = ? WHERE voided_at IS NULL", arrayOf(System.currentTimeMillis()))
            }
        }

        /** Database-enforced invariants from LEDGER_AND_DATABASE_DESIGN section 4 (backstop for domain checks). */
        val TRIGGERS: List<String> = listOf(
            """CREATE TRIGGER entry_shape BEFORE INSERT ON ledger_entry BEGIN
                 SELECT RAISE(ABORT,'bad entry type') WHERE NEW.type NOT IN ('DEBT','PAYMENT','REVERSAL');
                 SELECT RAISE(ABORT,'bad side') WHERE NEW.side NOT IN ('RECEIVABLE','PAYABLE');
                 SELECT RAISE(ABORT,'amount must be positive') WHERE NEW.amount_minor <= 0;
                 SELECT RAISE(ABORT,'effect does not match type') WHERE NOT (
                   (NEW.type='DEBT' AND NEW.effect_minor = NEW.amount_minor) OR
                   (NEW.type='PAYMENT' AND NEW.effect_minor = -NEW.amount_minor) OR
                   (NEW.type='REVERSAL' AND NEW.reverses_entry_id IS NOT NULL AND ABS(NEW.effect_minor) = NEW.amount_minor));
                 SELECT RAISE(ABORT,'party needs a matching role') WHERE NEW.type <> 'REVERSAL' AND NOT EXISTS (
                   SELECT 1 FROM party p WHERE p.id = NEW.party_id AND
                     ((NEW.side='RECEIVABLE' AND p.is_customer=1) OR (NEW.side='PAYABLE' AND p.is_supplier=1)));
                 SELECT RAISE(ABORT,'currency missing or disabled') WHERE NEW.type <> 'REVERSAL' AND NOT EXISTS (
                   SELECT 1 FROM currency c WHERE c.code = NEW.currency AND c.enabled = 1);
               END""",
            // Only description, due_date and entry_date may change (decision D-3); everything financial is locked.
            """CREATE TRIGGER entry_locked BEFORE UPDATE ON ledger_entry
               WHEN NEW.id IS NOT OLD.id OR NEW.reference IS NOT OLD.reference OR NEW.type IS NOT OLD.type
                 OR NEW.party_id IS NOT OLD.party_id OR NEW.side IS NOT OLD.side OR NEW.currency IS NOT OLD.currency
                 OR NEW.amount_minor IS NOT OLD.amount_minor OR NEW.effect_minor IS NOT OLD.effect_minor
                 OR NEW.created_at IS NOT OLD.created_at OR NEW.reverses_entry_id IS NOT OLD.reverses_entry_id
                 OR NEW.correction_of_id IS NOT OLD.correction_of_id OR NEW.actor IS NOT OLD.actor OR NEW.purpose IS NOT OLD.purpose
               BEGIN SELECT RAISE(ABORT,'financial fields are immutable; reverse and re-enter'); END""",
            "CREATE TRIGGER entry_no_delete BEFORE DELETE ON ledger_entry BEGIN SELECT RAISE(ABORT,'ledger_entry is append-only'); END",
            "CREATE TRIGGER audit_no_update BEFORE UPDATE ON audit_log BEGIN SELECT RAISE(ABORT,'audit_log is append-only'); END",
            "CREATE TRIGGER audit_no_delete BEFORE DELETE ON audit_log BEGIN SELECT RAISE(ABORT,'audit_log is append-only'); END",
            "CREATE TRIGGER alloc_no_delete BEFORE DELETE ON payment_allocation BEGIN SELECT RAISE(ABORT,'allocations are voided, not deleted'); END",
            """CREATE TRIGGER alloc_only_void BEFORE UPDATE ON payment_allocation
               WHEN NEW.id IS NOT OLD.id OR NEW.payment_entry_id IS NOT OLD.payment_entry_id
                 OR NEW.debt_entry_id IS NOT OLD.debt_entry_id OR NEW.amount_minor IS NOT OLD.amount_minor
                 OR NEW.created_at IS NOT OLD.created_at OR OLD.voided_at IS NOT NULL
               BEGIN SELECT RAISE(ABORT,'only voiding an active allocation is allowed'); END""",
            """CREATE TRIGGER reversal_rules BEFORE INSERT ON ledger_entry WHEN NEW.type='REVERSAL' BEGIN
                 SELECT RAISE(ABORT,'reversal target missing or is itself a reversal') WHERE NOT EXISTS
                   (SELECT 1 FROM ledger_entry o WHERE o.id=NEW.reverses_entry_id AND o.type IN ('DEBT','PAYMENT'));
                 SELECT RAISE(ABORT,'reversal must mirror the original') WHERE NOT EXISTS
                   (SELECT 1 FROM ledger_entry o WHERE o.id=NEW.reverses_entry_id AND o.party_id=NEW.party_id
                      AND o.side=NEW.side AND o.currency=NEW.currency AND o.amount_minor=NEW.amount_minor
                      AND o.effect_minor=-NEW.effect_minor);
                 SELECT RAISE(ABORT,'void active allocations of the debt first') WHERE EXISTS
                   (SELECT 1 FROM payment_allocation a WHERE a.debt_entry_id=NEW.reverses_entry_id AND a.voided_at IS NULL);
                 SELECT RAISE(ABORT,'void active allocations of the payment first') WHERE EXISTS
                   (SELECT 1 FROM payment_allocation a WHERE a.payment_entry_id=NEW.reverses_entry_id AND a.voided_at IS NULL);
               END""",
            """CREATE TRIGGER alloc_rules BEFORE INSERT ON payment_allocation BEGIN
                 SELECT RAISE(ABORT,'allocation amount must be positive') WHERE NEW.amount_minor <= 0;
                 SELECT RAISE(ABORT,'allocation needs a PAYMENT and a DEBT of the same account') WHERE NOT EXISTS
                   (SELECT 1 FROM ledger_entry p JOIN ledger_entry d ON d.id=NEW.debt_entry_id
                     WHERE p.id=NEW.payment_entry_id AND p.type='PAYMENT' AND d.type='DEBT'
                       AND p.party_id=d.party_id AND p.side=d.side AND p.currency=d.currency);
                 SELECT RAISE(ABORT,'payment or debt already reversed') WHERE EXISTS
                   (SELECT 1 FROM ledger_entry r WHERE r.reverses_entry_id IN (NEW.payment_entry_id, NEW.debt_entry_id));
                 SELECT RAISE(ABORT,'allocation exceeds payment amount') WHERE
                   (SELECT COALESCE(SUM(amount_minor),0) FROM payment_allocation WHERE payment_entry_id=NEW.payment_entry_id AND voided_at IS NULL)
                   + NEW.amount_minor > (SELECT amount_minor FROM ledger_entry WHERE id=NEW.payment_entry_id);
                 SELECT RAISE(ABORT,'allocation exceeds debt amount') WHERE
                   (SELECT COALESCE(SUM(amount_minor),0) FROM payment_allocation WHERE debt_entry_id=NEW.debt_entry_id AND voided_at IS NULL)
                   + NEW.amount_minor > (SELECT amount_minor FROM ledger_entry WHERE id=NEW.debt_entry_id);
               END""",
        )

        /**
         * Every migration this database has, oldest first, as one list.
         *
         * A version bump is one entry here, and nothing else. The app's four builders and the migration tests' builders
         * all add this array, so a new step cannot reach the app and miss a test. The miss this list exists to prevent:
         * 6 -> 7 was added to the app's builders by hand and not to the six tests that open an old book, and all six
         * went red on a run whose unit tests had otherwise passed.
         */
        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8
        )

        /**
         * The stored mark of the trigger set: a hash of the trigger text, kept in the database header (PRAGMA
         * application_id). A book that has no mark (0: made before this existed) or an older one is out of date. A change
         * to any trigger changes the hash, so nobody has to remember to bump a number. 0 is kept free for "no mark".
         */
        val TRIGGERS_MARK: Int = TRIGGERS.joinToString("\n").hashCode().let { if (it == 0) 1 else it }

        /** The name in a "CREATE TRIGGER name ..." statement. */
        fun triggerName(sql: String): String = Regex("CREATE TRIGGER (\\w+)").find(sql)!!.groupValues[1]

        /** One read: does the book already carry the current trigger set? */
        fun triggersAreCurrent(db: SupportSQLiteDatabase): Boolean =
            db.query("PRAGMA application_id").use { it.moveToFirst() && it.getInt(0) == TRIGGERS_MARK }

        /**
         * Install in [androidx.room.RoomDatabase.Callback.onCreate]. Each trigger is dropped by name first, so running it on
         * a book that already has the trigger replaces the old body instead of throwing, and the mark is written in the
         * same transaction, so a book never has the mark without the triggers.
         */
        fun installTriggers(db: SupportSQLiteDatabase) {
            db.beginTransaction()
            try {
                TRIGGERS.forEach { db.execSQL("DROP TRIGGER IF EXISTS " + triggerName(it)); db.execSQL(it) }
                db.execSQL("PRAGMA application_id = " + TRIGGERS_MARK)
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }

        /**
         * The onOpen step. A read-only handle does nothing (it cannot write). A book whose mark matches does nothing
         * either: a normal open is one header read and no write. Otherwise the current set is installed.
         */
        fun installTriggersIfStale(db: SupportSQLiteDatabase) {
            if (db.isReadOnly || triggersAreCurrent(db)) return
            installTriggers(db)
        }
    }
}
