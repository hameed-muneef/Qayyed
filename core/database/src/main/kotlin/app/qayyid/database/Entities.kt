package app.qayyid.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "business")
data class BusinessEntity(
    @PrimaryKey val id: Int = 1,
    val name: String,
    /** ISO country code chosen at first run, changeable with a warning (OD-36 proposal). */
    val country: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** What new entries start in. Empty means the country currency, so a book that never chose one reads exactly as before. */
    @ColumnInfo(name = "default_currency") val defaultCurrency: String = "",
    /** The currency every amount is also shown in. Empty means the country currency. */
    @ColumnInfo(name = "fx_base") val fxBase: String = "",
)

/**
 * Display-only exchange rate: 1 [code] = [scaledRate] / 10^6 of the book's display currency, set on [rateDate].
 * It lives in the book, not in prefs, because a restore has to bring it back: a rate that lives outside the backup is a
 * rate the merchant has to type again on every new phone, and tonight he lost exactly that.
 */
@Entity(tableName = "fx_rate")
data class FxRateEntity(
    @PrimaryKey val code: String,
    @ColumnInfo(name = "scaled_rate") val scaledRate: Long,
    @ColumnInfo(name = "rate_date") val rateDate: String,
)

@Entity(tableName = "currency")
data class CurrencyEntity(
    @PrimaryKey val code: String,
    @ColumnInfo(name = "minor_exponent") val minorExponent: Int = 2,
    @ColumnInfo(name = "display_decimals") val displayDecimals: Int = 2,
    val enabled: Boolean = true,
)

@Entity(tableName = "party")
data class PartyEntity(
    @PrimaryKey val id: String,
    val name: String,
    val phone: String?,
    @ColumnInfo(name = "is_customer") val isCustomer: Boolean,
    @ColumnInfo(name = "is_supplier") val isSupplier: Boolean,
    @ColumnInfo(name = "archived_at") val archivedAt: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Entity(
    tableName = "ledger_entry",
    indices = [
        Index(value = ["reference"], unique = true),
        Index(value = ["reverses_entry_id"], unique = true),
        Index(value = ["party_id", "side", "currency", "entry_date"]),
        Index(value = ["entry_date"]),
    ],
)
data class LedgerEntryEntity(
    @PrimaryKey val id: String,
    val reference: String,
    val type: String, // DEBT | PAYMENT | REVERSAL
    @ColumnInfo(name = "party_id") val partyId: String,
    val side: String, // RECEIVABLE | PAYABLE
    val currency: String,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    @ColumnInfo(name = "effect_minor") val effectMinor: Long,
    @ColumnInfo(name = "entry_date") val entryDate: String,
    @ColumnInfo(name = "due_date") val dueDate: String?,
    val description: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "reverses_entry_id") val reversesEntryId: String?,
    @ColumnInfo(name = "correction_of_id") val correctionOfId: String?,
    val actor: String,
    /**
     * Why this row exists. "" = an ordinary debt or payment. [PURPOSE_WALLET_DEPOSIT] = the merchant put this money in
     * the customer's prepaid wallet. Display and audit distinction only: the balance rule does not look at it, because
     * an ordinary unallocated payment is the same money under the same read-time spread (see domain Wallet).
     */
    @ColumnInfo(name = "purpose", defaultValue = "") val purpose: String = PURPOSE_NONE,
) {
    companion object {
        const val PURPOSE_NONE = ""
        const val PURPOSE_WALLET_DEPOSIT = "wallet_deposit"
    }
}

@Entity(
    tableName = "payment_allocation",
    indices = [Index(value = ["payment_entry_id"]), Index(value = ["debt_entry_id"])],
)
data class AllocationEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "payment_entry_id") val paymentEntryId: String,
    @ColumnInfo(name = "debt_entry_id") val debtEntryId: String,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "voided_at") val voidedAt: Long?,
    /**
     * Who put this row here. MANUAL: the merchant placed the money on that debt by hand (allocate /
     * replaceAllocations), so it is an instruction and is never re-spread. AUTO: written by the old write-time FIFO
     * spread; nothing writes it any more, and migration 1->2 voided every row that had it, so it survives only as a
     * record of what the migration removed. Read paths treat a live MANUAL row as the payment's coverage.
     */
    @ColumnInfo(name = "origin", defaultValue = "manual") val origin: String = ORIGIN_MANUAL,
) {
    companion object {
        const val ORIGIN_MANUAL = "manual"
        const val ORIGIN_AUTO = "auto"

        /**
         * Placed by the wallet rather than by the merchant's hand: a customer's own prepaid money covering what he owes.
         * Same table, same caps, its own audit action (wallet.collect, wallet.cover) so the book can always say where a
         * placement came from.
         */
        const val ORIGIN_WALLET = "wallet"
    }
}

@Entity(tableName = "reference_counter")
data class ReferenceCounterEntity(
    @PrimaryKey val kind: String,
    @ColumnInfo(name = "next_value") val nextValue: Long,
)

@Entity(tableName = "audit_log", indices = [Index(value = ["entity_type", "entity_id"])])
data class AuditEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val at: Long,
    val actor: String,
    val action: String,
    @ColumnInfo(name = "entity_type") val entityType: String,
    @ColumnInfo(name = "entity_id") val entityId: String,
    @ColumnInfo(name = "before_json") val beforeJson: String?,
    @ColumnInfo(name = "after_json") val afterJson: String?,
    /** Why the change was made, when the merchant typed one. Null on every row written before v5 and on any change made without asking. */
    val reason: String? = null,
    @ColumnInfo(name = "prev_hash") val prevHash: ByteArray,
    val hash: ByteArray,
)

/**
 * One shared box: the group a set of operations belongs to. A book without a box is the ordinary single-device book,
 * and nothing about it changes.
 */
@Entity(tableName = "box")
data class BoxEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /**
     * True when THIS book made the box, false when it joined one by code.
     *
     * A box made here starts empty, so its history is known and the screen has nothing to warn about. A box joined by code, with no
     * restore behind it, is the one whose prior days this phone cannot know. False is the safe default: an older book that has no
     * such column reads as joined, which shows the line rather than hiding it.
     */
    @ColumnInfo(name = "created_here") val createdHere: Boolean = false,
)

/**
 * Where one ledger operation came from, for the shared-box file: which box, which device wrote it, when it was created
 * and when it was last changed. Kept beside the entry rather than inside it so the ledger's own table (and every reader
 * of it) stays exactly as it was. A row here is metadata only: it never decides a balance.
 */
/**
 * One day this phone handed to WhatsApp for a box.
 *
 * It lives in the book, not in this phone's settings, because it is a fact about the book: a phone that restores a backup, or a fresh
 * phone that joins the same box, must not be offered days that were already handed off. There is deliberately NO foreign key to `box`:
 * leaving a box deletes the box row, and a cascade would wipe exactly the history this table exists to keep (Fateh, 14 Dec 2026).
 */
@Entity(tableName = "box_sent_day", primaryKeys = ["box_id", "day"])
data class BoxSentDayEntity(
    @ColumnInfo(name = "box_id") val boxId: String,
    @ColumnInfo(name = "day") val day: String,
)

@Entity(tableName = "shared_op", indices = [Index(value = ["box_id", "updated_at"])])
data class SharedOpEntity(
    @PrimaryKey @ColumnInfo(name = "entry_id") val entryId: String,
    @ColumnInfo(name = "box_id") val boxId: String,
    @ColumnInfo(name = "device_id") val deviceId: String,
    @ColumnInfo(name = "device_name") val deviceName: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    val actor: String,
)
