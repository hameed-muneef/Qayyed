package app.qayyid.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface LedgerDao {
    // business, currency, party
    @Insert fun insertBusiness(b: BusinessEntity)
    @Query("SELECT * FROM business WHERE id = 1") fun business(): BusinessEntity?
    @Query("UPDATE business SET country = :country WHERE id = 1") fun setCountry(country: String)
    @Query("UPDATE business SET name = :name WHERE id = 1") fun setBusinessName(name: String)
    @Insert fun insertCurrency(c: CurrencyEntity)
    @Query("SELECT * FROM currency WHERE code = :code") fun currency(code: String): CurrencyEntity?
    @Query("UPDATE currency SET enabled = :enabled WHERE code = :code") fun setCurrencyEnabled(code: String, enabled: Boolean)
    /** Every row in that currency, cancelled and reversed ones included: they are still statement and export records. */
    @Query("SELECT COUNT(*) FROM ledger_entry WHERE currency = :code") fun entryCountInCurrency(code: String): Int
    @Query("UPDATE business SET default_currency = :code WHERE id = 1") fun setDefaultCurrency(code: String)
    @Query("UPDATE business SET fx_base = :code WHERE id = 1") fun setFxBase(code: String)
    @Query("SELECT * FROM fx_rate ORDER BY code") fun allFxRates(): List<FxRateEntity>
    @Query("SELECT COUNT(*) FROM fx_rate") fun fxRateCount(): Int
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun putFxRate(r: FxRateEntity)
    @Query("DELETE FROM fx_rate WHERE code = :code") fun deleteFxRate(code: String)
    @Query("DELETE FROM fx_rate") fun clearFxRates()
    /** An export that failed puts back the stamps it wrote, so no row looks exported that never left the phone. */
    @Query("DELETE FROM shared_op WHERE entry_id = :entryId") fun deleteSharedOp(entryId: String)
    /** The codes the book still holds a rate for. A keyed read: an empty table answers without a scan. */
    @Query("SELECT code FROM fx_rate") fun fxRateCodes(): List<String>
    /** Deletes the named rate records and nothing else: the predicate names what it removes. */
    @Query("DELETE FROM fx_rate WHERE code IN (:codes)") fun deleteFxRatesNamed(codes: List<String>)
    @Insert fun insertParty(p: PartyEntity)
    @Query("SELECT * FROM party WHERE id = :id") fun party(id: String): PartyEntity?
    @Query("UPDATE party SET archived_at = :at WHERE id = :id") fun archiveParty(id: String, at: Long)
    /** Only for a party that arrived archived and carries a balance: it comes back active (see LedgerRepository.importBox and BackupService). */
    @Query("UPDATE party SET archived_at = NULL WHERE id = :id") fun unarchiveParty(id: String)
    @Query("UPDATE party SET name = :name, phone = :phone WHERE id = :id") fun renameParty(id: String, name: String, phone: String?)

    /**
     * Gives a party the role a chosen side needs. The entry trigger refuses a row whose party lacks that role, and the
     * answer to that refusal is this: the merchant picked the side, so the party gains the role in the same transaction as
     * the row, rather than the row being written on the other side. Hameed, 12 Dec 2026: one person may be a customer and a
     * supplier at the same time.
     */
    @Query("UPDATE party SET is_customer = 1 WHERE id = :id") fun grantCustomerRole(id: String)
    @Query("UPDATE party SET is_supplier = 1 WHERE id = :id") fun grantSupplierRole(id: String)

    // entries
    @Insert fun insertEntry(e: LedgerEntryEntity)
    @Query("SELECT * FROM ledger_entry WHERE id = :id") fun entry(id: String): LedgerEntryEntity?
    @Query("SELECT * FROM ledger_entry ORDER BY rowid") fun allEntries(): List<LedgerEntryEntity>
    @Query("SELECT COUNT(*) FROM ledger_entry") fun entryCount(): Int
    @Query("SELECT EXISTS(SELECT 1 FROM ledger_entry WHERE reverses_entry_id = :id)") fun isReversed(id: String): Boolean

    /** The row id of the reversal this book holds for [id], or null when the entry is not reversed here. */
    @Query("SELECT id FROM ledger_entry WHERE reverses_entry_id = :id LIMIT 1") fun reversalIdOf(id: String): String?
    @Query("UPDATE ledger_entry SET description = :text WHERE id = :id") fun setDescription(id: String, text: String?)
    @Query("UPDATE ledger_entry SET entry_date = :date WHERE id = :id") fun setEntryDate(id: String, date: String)
    @Query("SELECT COALESCE(SUM(effect_minor),0) FROM ledger_entry WHERE party_id=:p AND side=:s AND currency=:c")
    fun balance(p: String, s: String, c: String): Long
    @Query("""SELECT COALESCE(SUM(effect_minor),0) FROM ledger_entry
              WHERE party_id=:p AND side=:s AND currency=:c AND entry_date < :from""")
    fun openingBalance(p: String, s: String, c: String, from: String): Long
    @Query("""SELECT COALESCE(SUM(effect_minor),0) FROM ledger_entry
              WHERE party_id=:p AND side=:s AND currency=:c AND entry_date >= :from AND entry_date <= :to""")
    fun periodEffect(p: String, s: String, c: String, from: String, to: String): Long
    @Query("""SELECT * FROM ledger_entry e WHERE party_id=:p AND side=:s AND currency=:c AND type=:type
              AND NOT EXISTS (SELECT 1 FROM ledger_entry r WHERE r.reverses_entry_id = e.id) ORDER BY rowid""")
    fun activeEntries(p: String, s: String, c: String, type: String): List<LedgerEntryEntity>
    @Query("SELECT DISTINCT party_id, side, currency FROM ledger_entry")
    fun accounts(): List<AccountRow>

    // full-table reads for backup
    @Query("SELECT * FROM business") fun allBusiness(): List<BusinessEntity>
    @Query("SELECT * FROM currency ORDER BY code") fun allCurrencies(): List<CurrencyEntity>
    @Query("SELECT * FROM party ORDER BY created_at, id") fun allParties(): List<PartyEntity>
    @Query("SELECT * FROM payment_allocation ORDER BY created_at, id") fun allAllocations(): List<AllocationEntity>
    @Query("SELECT * FROM reference_counter ORDER BY kind") fun allCounters(): List<ReferenceCounterEntity>
    @Insert fun insertCounter(c: ReferenceCounterEntity)

    // allocations
    // If an entry AMOUNT edit is ever added, it must re-validate every allocation row of that entry in the same
    // transaction: a payment's live rows must not sum above its new amount, and neither must a debt's. The write path
    // caps the sum today (LedgerRepository.recordPayment, allocate, replaceAllocations) and the entry_locked trigger
    // forbids changing amount_minor, so nothing enforces it here yet.
    @Insert fun insertAllocation(a: AllocationEntity)
    @Query("SELECT COALESCE(SUM(amount_minor),0) FROM payment_allocation WHERE debt_entry_id=:id AND voided_at IS NULL")
    fun allocatedToDebt(id: String): Long
    @Query("SELECT COALESCE(SUM(amount_minor),0) FROM payment_allocation WHERE payment_entry_id=:id AND voided_at IS NULL")
    fun allocatedFromPayment(id: String): Long
    @Query("SELECT COUNT(*) FROM payment_allocation WHERE debt_entry_id=:id AND voided_at IS NULL")
    fun activeAllocationsOfDebt(id: String): Int
    /** The live rows of one debt, so a screen can say how much of it the wallet covered when it was written. */
    @Query("SELECT * FROM payment_allocation WHERE debt_entry_id = :id AND voided_at IS NULL ORDER BY created_at, id")
    fun activeAllocationRowsOfDebt(id: String): List<AllocationEntity>
    @Query("UPDATE payment_allocation SET voided_at = :at WHERE payment_entry_id = :paymentId AND voided_at IS NULL")
    fun voidAllocationsOfPayment(paymentId: String, at: Long)
    @Query("SELECT * FROM payment_allocation WHERE payment_entry_id = :id AND voided_at IS NULL ORDER BY created_at, id") fun activeAllocationsOfPayment(id: String): List<AllocationEntity>
    @Query("SELECT * FROM payment_allocation WHERE id = :id") fun allocation(id: String): AllocationEntity?
    /** Every live allocation whose payment sits in this account; the wallet rule replays the account's spread from these. */
    @Query("""SELECT a.* FROM payment_allocation a JOIN ledger_entry e ON e.id = a.payment_entry_id
              WHERE e.party_id=:p AND e.side=:s AND e.currency=:c AND a.voided_at IS NULL""")
    fun liveAllocationsForAccount(p: String, s: String, c: String): List<AllocationEntity>
    @Query("SELECT * FROM payment_allocation WHERE (payment_entry_id = :id OR debt_entry_id = :id) AND voided_at IS NULL")
    fun liveAllocationsOn(id: String): List<AllocationEntity>
    @Query("UPDATE payment_allocation SET voided_at = :at WHERE id = :id AND voided_at IS NULL") fun voidAllocation(id: String, at: Long): Int

    // reference counters
    @Query("INSERT OR IGNORE INTO reference_counter(kind, next_value) VALUES(:kind, 1)") fun ensureCounter(kind: String)
    @Query("SELECT next_value FROM reference_counter WHERE kind = :kind") fun counter(kind: String): Long
    @Query("UPDATE reference_counter SET next_value = next_value + 1 WHERE kind = :kind") fun bumpCounter(kind: String)
    /** Used by an import to step over the numbers a file already carries, so this book never mints one of them again. */
    @Query("UPDATE reference_counter SET next_value = :value WHERE kind = :kind") fun setCounter(kind: String, value: Long)

    // shared boxes: the box itself, and where each operation came from
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun insertBox(b: BoxEntity)
    @Query("SELECT * FROM box ORDER BY created_at") fun boxes(): List<BoxEntity>
    @Query("SELECT * FROM box WHERE id = :id") fun box(id: String): BoxEntity?
    @Query("DELETE FROM box WHERE id = :id") fun deleteBox(id: String)
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun insertSharedOp(op: SharedOpEntity)

    @Query("SELECT day FROM box_sent_day WHERE box_id = :boxId") fun boxSentDays(boxId: String): List<String>
    /** Idempotent by primary key: handing the same day off twice writes one row. */
    @Insert(onConflict = OnConflictStrategy.IGNORE) fun insertBoxSentDay(day: BoxSentDayEntity)
    @Query("SELECT COUNT(*) FROM box_sent_day") fun boxSentDayCount(): Int
    @Query("SELECT * FROM shared_op ORDER BY updated_at, entry_id") fun allSharedOps(): List<SharedOpEntity>
    @Query("SELECT COUNT(*) FROM box") fun boxCount(): Int
    @Query("SELECT COUNT(*) FROM shared_op") fun sharedOpCount(): Int
    @Query("SELECT * FROM shared_op WHERE entry_id = :entryId") fun sharedOp(entryId: String): SharedOpEntity?
    @Query("SELECT * FROM shared_op WHERE box_id = :boxId ORDER BY updated_at") fun sharedOps(boxId: String): List<SharedOpEntity>
    @Query("SELECT * FROM shared_op WHERE box_id = :boxId AND updated_at >= :from AND updated_at <= :to ORDER BY updated_at") fun sharedOpsBetween(boxId: String, from: Long, to: Long): List<SharedOpEntity>
    /** Newest change to one entry as the audit trail records it: an edit is picked up here, so no write path has to remember to report itself to the box. */
    @Query("SELECT MAX(at) FROM audit_log WHERE entity_type = 'ledger_entry' AND entity_id = :id") fun lastEntryEditAt(id: String): Long?
    @Query("SELECT MAX(at) FROM audit_log WHERE entity_type = 'party' AND entity_id = :id") fun lastPartyEditAt(id: String): Long?
    /** An imported customer, written whole: the party table has no append-only rule, and a rename is the only change it can take. */
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun upsertParty(p: PartyEntity)
    /** The three fields the ledger lets a merchant change after the fact (D-3). Everything financial is locked by trigger. */
    @Query("UPDATE ledger_entry SET description = :description, due_date = :dueDate, entry_date = :entryDate WHERE id = :id")
    fun updateEditable(id: String, description: String?, dueDate: String?, entryDate: String)

    // audit
    @Insert fun insertAudit(a: AuditEntity)
    @Query("SELECT * FROM audit_log ORDER BY seq") fun auditAll(): List<AuditEntity>
    @Query("SELECT * FROM audit_log ORDER BY seq DESC LIMIT 1") fun lastAudit(): AuditEntity?
    /** The newest [limit] audit rows, newest first: what the edit log screen shows. */
    @Query("SELECT * FROM audit_log ORDER BY seq DESC LIMIT :limit") fun auditRecent(limit: Int): List<AuditEntity>

    // empty-database gate for a restore, and one-pass sums for the balance identity
    @Query("SELECT COUNT(*) FROM party") fun partyCount(): Int
    @Query("SELECT COUNT(*) FROM currency") fun currencyCount(): Int
    @Query("SELECT COUNT(*) FROM payment_allocation") fun allocationCount(): Int
    @Query("SELECT COUNT(*) FROM reference_counter") fun counterCount(): Int
    @Query("SELECT COUNT(*) FROM audit_log") fun auditCount(): Int
    @Query("""SELECT COALESCE(SUM(e.amount_minor),0) FROM ledger_entry e
              WHERE e.party_id=:p AND e.side=:s AND e.currency=:c AND e.type=:type
                AND NOT EXISTS (SELECT 1 FROM ledger_entry r WHERE r.reverses_entry_id = e.id)""")
    fun activeAmount(p: String, s: String, c: String, type: String): Long
    @Query("""SELECT COALESCE(SUM(a.amount_minor),0) FROM payment_allocation a
              JOIN ledger_entry e ON e.id = a.debt_entry_id
              WHERE a.voided_at IS NULL AND e.party_id=:p AND e.side=:s AND e.currency=:c
                AND NOT EXISTS (SELECT 1 FROM ledger_entry r WHERE r.reverses_entry_id = e.id)""")
    fun allocatedToActiveDebts(p: String, s: String, c: String): Long
    @Query("""SELECT COALESCE(SUM(a.amount_minor),0) FROM payment_allocation a
              JOIN ledger_entry e ON e.id = a.payment_entry_id
              WHERE a.voided_at IS NULL AND e.party_id=:p AND e.side=:s AND e.currency=:c
                AND NOT EXISTS (SELECT 1 FROM ledger_entry r WHERE r.reverses_entry_id = e.id)""")
    fun allocatedFromActivePayments(p: String, s: String, c: String): Long
}

data class AccountRow(
    @androidx.room.ColumnInfo(name = "party_id") val partyId: String,
    val side: String,
    val currency: String,
)
