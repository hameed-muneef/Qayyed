package app.qayyid.domain

/**
 * In-memory implementation of the ledger rules in docs/architecture/LEDGER_AND_DATABASE_DESIGN.md.
 * Pure Kotlin, no Android, no database. The Room layer will persist the same rules later.
 * Rules: append-only entries, positive integer minor units, derived balances, reversal cancels one
 * entry exactly once, allocations link a payment to a debt of the same account.
 */
enum class Side { RECEIVABLE, PAYABLE }
enum class EntryType { DEBT, PAYMENT, REVERSAL }

data class AccountKey(val partyId: String, val side: Side, val currency: String)

data class Entry(
    val id: String,
    val type: EntryType,
    val account: AccountKey,
    val amount: Minor,
    /** Signed effect on the balance: DEBT +amount, PAYMENT -amount, REVERSAL minus the reversed effect. */
    val effect: Long,
    val entryDate: String,
    val reversesId: String? = null,
    val correctionOfId: String? = null,
    /**
     * When the row was written (epoch millis) and the reference the reader sees ("D-000016"). They are here so a reader
     * of in-memory rows can put one day's entries in the book's own order ([BookOrder]) instead of the order they arrived
     * in: a statement's running balance is printed line by line and a different sequence prints a different balance per
     * line. A row that carries neither (built by hand, or read from a source that had no such fields) falls back to the
     * date and the id.
     */
    val createdAt: Long = 0L,
    val reference: String = "",
)

class Allocation(val id: String, val paymentId: String, val debtId: String, val amount: Minor, var voided: Boolean = false)

sealed interface LedgerError {
    data object AmountNotPositive : LedgerError
    data object AmountTooLarge : LedgerError
    data object UnknownEntry : LedgerError
    data object CurrencyDisabled : LedgerError
    /** A currency that holds records cannot be switched off; the count is what the settings screen shows. */
    data class CurrencyInUse(val records: Int) : LedgerError
    data object CurrencyIsCountry : LedgerError
    data object CurrencyIsDefault : LedgerError
    /** The display currency: switching it off would leave the equivalent lines with nothing to convert to. */
    data object CurrencyIsDisplay : LedgerError
    /** Not on this plan. The rule is in CurrencyPolicy; this is how the write path reports it. */
    data object CurrencyNeedsPro : LedgerError
    data object AlreadyReversed : LedgerError
    data object CannotReverseReversal : LedgerError
    /**
     * A reversal dated before the movement it undoes. The pair then reads as money going out before it came in, and every period
     * between the two dates is wrong in both directions (deep check, 22 Dec 2026).
     */
    data object ReversalBeforeOriginal : LedgerError
    /**
     * The movement belongs to an archived party, and undoing it would put a balance back on someone who is on no list. Archiving is
     * refused while money is owed, so this is the one path that can reopen a balance on an archived party; it is refused here and the
     * merchant is told to bring the party back first (deep check, 22 Dec 2026).
     */
    data object PartyArchived : LedgerError
    /**
     * The cashbook could not be read, so a currency cannot be switched off: the guard that refuses to disable a currency holding cash rows
     * has no honest count to read, and guessing zero would let a merchant switch off a currency his till still holds (deep check, 22 Dec 2026).
     */
    data object CashbookUnreadable : LedgerError
    data object AllocationExceedsPayment : LedgerError
    data object AllocationExceedsDebt : LedgerError
    data object AllocationMismatch : LedgerError
    /** The allocation was already voided; voiding it again is refused instead of reaching the database trigger. */
    data object AllocationAlreadyVoided : LedgerError
    data object EntryReversed : LedgerError
    data object DebtHasActiveAllocations : LedgerError
    /** The customer holds nothing in his wallet, or holds nothing the debts in front of him could use. */
    data object NothingInWallet : LedgerError
    data object NotAPayment : LedgerError
    data object NotADebt : LedgerError
    data object InvalidDate : LedgerError
    /**
     * A movement dated after today. The owner's decision (14 Dec 2026, «ارفض التاريخ المستقبلي»): rejected at entry rather than kept as a pending
     * line, because a row that reduces the open debt today while appearing in no cash period is a figure the merchant cannot reconcile.
     */
    data object FutureDate : LedgerError
    data object InvalidCorrection : LedgerError
    data object PartyNeedsRole : LedgerError
    /** A party name that is blank, or that carries a control character: it is written into headers and file names. */
    data object PartyNameInvalid : LedgerError
    /** A party name over [ShopName.PARTY_MAX] code points: refused, never cut, so the merchant sees it and shortens it. */
    data object PartyNameTooLong : LedgerError
    /**
     * A rename onto a name another live party already has. Two rows with one name cannot be told apart in a list, a statement header or a
     * reminder, and the new-transaction screen already refuses to pick between them - so the rename is refused the same way rather than
     * splitting one person's history across two accounts that read identically (17 Dec 2026).
     */
    data object PartyNameDuplicate : LedgerError
    /** A shop name that is blank, or carries a control character: it is written into every statement header and backup. */
    data object BusinessNameInvalid : LedgerError
    /** Free plan: no new customers beyond 30 (D-11). Existing customers are never blocked. */
    data object FreeLimitReached : LedgerError
    data object UnknownParty : LedgerError
    /**
     * A customer cannot be deleted while any currency still shows a balance for him. Deleting him would take the row off
     * every list while the books still say he owes money, so the ledger refuses instead of hiding a debt.
     */
    data object PartyHasBalance : LedgerError

    /**
     * The BOOK refused the write after the domain checks had passed: a trigger's RAISE(ABORT) or a unique index, as when two saves race.
     * Nothing was written. It is the value's refusal, not the phone's: the merchant's next move is to change what he entered, so it does not
     * share the storage line, which tells him to free space and restart.
     */
    data object RefusedByBook : LedgerError

    /**
     * The phone could not store the write: a full disk, a corrupt or unopenable file. Nothing was written, and the same save fails the same
     * way until there is space, which is why it keeps its own line.
     */
    data object Storage : LedgerError
}

/**
 * The one rule for the shop's own name, used at first run and at the edit row. A name is refused when it is blank, or
 * carries a control character (a pasted newline) or an invisible format character (zero-width, bidi marks and overrides,
 * soft hyphen, BOM: Unicode category Cf), because those can reorder or hide the name in every statement header. The two
 * joiners U+200C and U+200D stay: Arabic and Persian shaping can need them. Every kind of space (NBSP, ideographic space,
 * thin spaces) counts as a space: edges are trimmed and inner runs collapse to one ASCII space. The name is cut at
 * [MAX] code points, never in the middle of a surrogate pair.
 *
 * This is an INPUT rule only. The backup reader (BackupService Rows.nm) must never refuse a file because of a Cf
 * character in a name: a restore that blocks on a name is a worse failure than the name.
 */
object ShopName {
    const val MAX = 60

    /** A customer's or supplier's name: the same rule, a longer limit. Over it the name is refused (LedgerError.PartyNameTooLong), not cut. */
    const val PARTY_MAX = 120

    private fun refused(c: Int): Boolean =
        c < 0x20 || c == 0x7F || c == 0x85 || c == 0x2028 || c == 0x2029 ||
            (Character.getType(c) == Character.FORMAT.toInt() && c != 0x200C && c != 0x200D)

    /** [max] is the cut length in code points: the shop name's [MAX] by default, a longer one for a customer or supplier name. */
    fun clean(raw: String, max: Int = MAX): String? {
        val cps = raw.codePoints().toArray()
        if (cps.any { refused(it) }) return null
        val sb = StringBuilder()
        var pendingSpace = false
        for (c in cps) {
            if (Character.isSpaceChar(c)) { pendingSpace = sb.isNotEmpty(); continue }
            if (pendingSpace) { sb.append(' '); pendingSpace = false }
            sb.appendCodePoint(c)
        }
        if (sb.isEmpty()) return null
        val out = sb.toString()
        if (out.codePointCount(0, out.length) <= max) return out
        val cut = out.substring(0, out.offsetByCodePoints(0, max)).trimEnd { Character.isSpaceChar(it.code) }
        return cut.ifEmpty { null }
    }
}

sealed interface Result<out T> {
    data class Ok<T>(val value: T) : Result<T>
    data class Err(val error: LedgerError) : Result<Nothing>
}

/** Dates are stored as ISO text (yyyy-MM-dd) and compared as text, so only exact ISO dates are allowed. */
object IsoDate {
    fun isValid(s: String?): Boolean {
        if (s == null || s.length != 10) return false
        return try { java.time.LocalDate.parse(s).toString() == s } catch (_: java.time.format.DateTimeParseException) { false }
    }
}

class Ledger(private val enabledCurrencies: Set<String>) {
    private val entriesById = LinkedHashMap<String, Entry>()
    private val allocations = ArrayList<Allocation>()
    /** Entry ids that a reversal points at. Kept as a set so [isReversed] is a lookup, not a scan of every entry. */
    private val reversedIds = HashSet<String>()
    private var seq = 0

    val entries: List<Entry> get() = entriesById.values.toList()
    val activeAllocations: List<Allocation> get() = allocations.filter { !it.voided }

    private fun nextId(prefix: String) = "$prefix-${++seq}"
    private fun err(e: LedgerError) = Result.Err(e)

    private fun checkAmount(a: Minor): LedgerError? = when {
        a.units <= 0 -> LedgerError.AmountNotPositive
        a.units > MAX_UNITS -> LedgerError.AmountTooLarge
        else -> null
    }

    fun isReversed(entryId: String) = entryId in reversedIds

    fun recordDebt(account: AccountKey, amount: Minor, date: String, correctionOf: String? = null): Result<Entry> {
        checkAmount(amount)?.let { return err(it) }
        if (!IsoDate.isValid(date)) return err(LedgerError.InvalidDate)
        if (account.currency !in enabledCurrencies) return err(LedgerError.CurrencyDisabled)
        checkCorrection(correctionOf, account)?.let { return err(it) }
        val e = Entry(nextId("D"), EntryType.DEBT, account, amount, amount.units, date, correctionOfId = correctionOf)
        entriesById[e.id] = e
        return Result.Ok(e)
    }

    /** [allocs] maps debt id to amount. All-or-nothing: any error leaves the ledger unchanged. */
    fun recordPayment(
        account: AccountKey, amount: Minor, date: String,
        allocs: Map<String, Minor> = emptyMap(), correctionOf: String? = null,
    ): Result<Entry> {
        checkAmount(amount)?.let { return err(it) }
        if (!IsoDate.isValid(date)) return err(LedgerError.InvalidDate)
        if (account.currency !in enabledCurrencies) return err(LedgerError.CurrencyDisabled)
        checkCorrection(correctionOf, account)?.let { return err(it) }
        // Check each amount first (each is capped), so the sum below cannot overflow.
        for ((_, a) in allocs) checkAmount(a)?.let { return err(it) }
        val total = allocs.values.sumOf { it.units }
        if (total > amount.units) return err(LedgerError.AllocationExceedsPayment)
        for ((debtId, a) in allocs) {
            checkAllocatable(debtId, account, a)?.let { return err(it) }
        }
        val e = Entry(nextId("P"), EntryType.PAYMENT, account, amount, -amount.units, date, correctionOfId = correctionOf)
        entriesById[e.id] = e
        for ((debtId, a) in allocs) allocations += Allocation(nextId("A"), e.id, debtId, a)
        return Result.Ok(e)
    }

    /** A correction must point at an existing DEBT or PAYMENT of the same account. */
    private fun checkCorrection(id: String?, account: AccountKey): LedgerError? {
        if (id == null) return null
        val o = entriesById[id] ?: return LedgerError.InvalidCorrection
        if (o.type == EntryType.REVERSAL || o.account != account) return LedgerError.InvalidCorrection
        return null
    }

    private fun checkAllocatable(debtId: String, account: AccountKey, a: Minor): LedgerError? {
        val debt = entriesById[debtId] ?: return LedgerError.UnknownEntry
        if (debt.type != EntryType.DEBT) return LedgerError.NotADebt
        if (debt.account != account) return LedgerError.AllocationMismatch
        if (isReversed(debtId)) return LedgerError.EntryReversed
        if (a.units > outstanding(debtId)) return LedgerError.AllocationExceedsDebt
        return null
    }

    /** Allocate part of an existing (for example unallocated) payment to a debt. */
    fun allocate(paymentId: String, debtId: String, amount: Minor): Result<Allocation> {
        checkAmount(amount)?.let { return err(it) }
        val p = entriesById[paymentId] ?: return err(LedgerError.UnknownEntry)
        if (p.type != EntryType.PAYMENT) return err(LedgerError.NotAPayment)
        if (isReversed(paymentId)) return err(LedgerError.EntryReversed)
        if (amount.units > unallocated(paymentId)) return err(LedgerError.AllocationExceedsPayment)
        checkAllocatable(debtId, p.account, amount)?.let { return err(it) }
        val a = Allocation(nextId("A"), paymentId, debtId, amount)
        allocations += a
        return Result.Ok(a)
    }

    /**
     * Reverse one entry exactly once. Reversing a payment voids its allocations.
     * Reversing a debt that still has active allocations is refused (void them first).
     */
    fun reverse(entryId: String, date: String): Result<Entry> {
        val orig = entriesById[entryId] ?: return err(LedgerError.UnknownEntry)
        if (!IsoDate.isValid(date)) return err(LedgerError.InvalidDate)
        if (orig.type == EntryType.REVERSAL) return err(LedgerError.CannotReverseReversal)
        // A reversal cannot be dated before the movement it undoes: the pair would then move money out before it came in.
        if (date < orig.entryDate) return err(LedgerError.ReversalBeforeOriginal)
        if (isReversed(entryId)) return err(LedgerError.AlreadyReversed)
        if (orig.type == EntryType.DEBT && allocations.any { !it.voided && it.debtId == entryId }) {
            return err(LedgerError.DebtHasActiveAllocations)
        }
        if (orig.type == EntryType.PAYMENT) allocations.filter { it.paymentId == entryId }.forEach { it.voided = true }
        val r = Entry(nextId("R"), EntryType.REVERSAL, orig.account, orig.amount, -orig.effect, date, reversesId = entryId)
        entriesById[r.id] = r
        reversedIds += entryId
        return Result.Ok(r)
    }

    /** Void one allocation (allocations are never edited or deleted). */
    fun voidAllocation(allocationId: String): Result<Unit> {
        val a = allocations.firstOrNull { it.id == allocationId } ?: return err(LedgerError.UnknownEntry)
        a.voided = true
        return Result.Ok(Unit)
    }

    // ---- derived quantities ----
    fun balance(account: AccountKey): Long = entriesById.values.filter { it.account == account }.sumOf { it.effect }

    fun accounts(): Set<AccountKey> = entriesById.values.map { it.account }.toSet()

    fun allocatedToDebt(debtId: String) = allocations.filter { !it.voided && it.debtId == debtId }.sumOf { it.amount.units }
    fun allocatedFromPayment(paymentId: String) = allocations.filter { !it.voided && it.paymentId == paymentId }.sumOf { it.amount.units }
    fun outstanding(debtId: String) = entriesById.getValue(debtId).amount.units - allocatedToDebt(debtId)
    fun unallocated(paymentId: String) = entriesById.getValue(paymentId).amount.units - allocatedFromPayment(paymentId)

    private fun active(type: EntryType, account: AccountKey) =
        entriesById.values.filter { it.type == type && it.account == account && !isReversed(it.id) }

    /** Identity from the design: balance = sum(outstanding of active debts) - sum(unallocated of active payments). */
    fun identityHolds(account: AccountKey): Boolean {
        val debts = active(EntryType.DEBT, account).sumOf { outstanding(it.id) }
        val pays = active(EntryType.PAYMENT, account).sumOf { unallocated(it.id) }
        return balance(account) == debts - pays
    }

    /** Opening and closing per account for a period, by entry date (ISO strings compare correctly). */
    fun statement(account: AccountKey, from: String, to: String): Pair<Long, Long> {
        val opening = entriesById.values.filter { it.account == account && it.entryDate < from }.sumOf { it.effect }
        val inPeriod = entriesById.values.filter { it.account == account && it.entryDate >= from && it.entryDate <= to }.sumOf { it.effect }
        return opening to (opening + inPeriod)
    }

    companion object {
        /**
         * A read-only view over entries that already live in storage, for statements and exports.
         * Nothing is re-validated or re-recorded: the stored rows are the truth, this only lets the
         * statement code read them. Do not record new entries on the result.
         */
        fun ofStoredEntries(currencies: Set<String>, stored: List<Entry>): Ledger {
            val l = Ledger(currencies)
            for (e in stored) {
                l.entriesById[e.id] = e
                e.reversesId?.let { l.reversedIds += it }
            }
            return l
        }

        /** Documented cap: 10^13 minor units. */
        const val MAX_UNITS = 10_000_000_000_000L
    }
}
