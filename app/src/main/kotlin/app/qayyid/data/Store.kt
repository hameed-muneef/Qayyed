package app.qayyid.data

import app.qayyid.database.AllocationEntity
import app.qayyid.database.BusinessEntity
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.LedgerRepository
import app.qayyid.database.PartyEntity
import app.qayyid.database.QayyidDatabase
import app.qayyid.domain.CollectionReminders
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import java.time.LocalDate

/** A stored date that fails to parse must never break a whole screen: it counts as today. */
internal fun safeDate(s: String): java.time.LocalDate = try { java.time.LocalDate.parse(s) } catch (_: java.time.format.DateTimeParseException) { java.time.LocalDate.now() }

/** Everything the screens show, read in one consistent pass. Plain data, safe to hold in UI state. */
class Snapshot(
    val business: BusinessEntity?,
    val currencies: List<String>,
    val parties: List<PartyEntity>,
    val entries: List<LedgerEntryEntity>,
    /** Stored payment allocations (active and voided; readers filter voidedAt). Empty only in tests and on old data. */
    val allocations: List<AllocationEntity> = emptyList(),
) {
    /** The empty-home rule: no parties and no entries at all (a supplier-only or archived-only shop has data). HomeScreen and the unit test both use this. */
    val isEmptyShop: Boolean get() = parties.isEmpty() && entries.isEmpty()
    val reversedIds: Set<String> = entries.mapNotNull { it.reversesEntryId }.toSet()
    private val sums = HashMap<Triple<String, String, String>, Long>()
    init { for (e in entries) sums.merge(Triple(e.partyId, e.side, e.currency), e.effectMinor, Long::plus) }

    // Lookup tables built once per snapshot (lazily, insertion order kept). Before, every per-person or per-day question
    // scanned ALL entries: with 10k entries and a few hundred customers the Collection / aging / week screens did millions of
    // comparisons on the main thread each time they were composed.
    private val byAccount: Map<Triple<String, String, String>, List<LedgerEntryEntity>> by lazy { entries.groupBy { Triple(it.partyId, it.side, it.currency) } }
    private val byPartySide: Map<Pair<String, String>, List<LedgerEntryEntity>> by lazy { entries.groupBy { it.partyId to it.side } }
    private val byKind: Map<Triple<String, String, String>, List<LedgerEntryEntity>> by lazy { entries.groupBy { Triple(it.type, it.side, it.currency) } }
    private val partyById: Map<String, PartyEntity> by lazy { parties.associateBy { it.id } }
    // Stored allocations, summed once per debt and per payment. Reads never re-derive which debt a payment covered.
    private val allocToByDebt: Map<String, Long> by lazy { allocations.filter { it.voidedAt == null }.groupBy { it.debtEntryId }.mapValues { (_, v) -> v.sumOf { it.amountMinor } } }
    private val allocFromByPayment: Map<String, Long> by lazy { allocations.filter { it.voidedAt == null }.groupBy { it.paymentEntryId }.mapValues { (_, v) -> v.sumOf { it.amountMinor } } }

    fun party(id: String) = partyById[id]
    fun balance(partyId: String, side: Side, currency: String) = sums[Triple(partyId, side.name, currency)] ?: 0L

    /** Currencies in which this party has any entry on this side, with the current balance. */
    fun balances(partyId: String, side: Side): List<Pair<String, Long>> =
        currencies.filter { sums.containsKey(Triple(partyId, side.name, it)) }.map { it to balance(partyId, side, it) }

    /** Total per currency for a side. Never summed across currencies. */
    fun totals(side: Side): List<Pair<String, Long>> =
        currencies.map { c -> c to entries.filter { it.side == side.name && it.currency == c }.sumOf { it.effectMinor } }
            .filter { (c, v) -> v != 0L || entries.any { it.side == side.name && it.currency == c } }

    fun partiesOf(side: Side): List<PartyEntity> =
        parties.filter { it.archivedAt == null && (if (side == Side.RECEIVABLE) it.isCustomer else it.isSupplier) }

    fun entriesOf(partyId: String, side: Side): List<LedgerEntryEntity> =
        (byPartySide[partyId to side.name] ?: emptyList()).asReversed()

    private fun live(e: LedgerEntryEntity) = e.type != "REVERSAL" && e.id !in reversedIds

    /** Sum of non-cancelled entries of a type on a side in one currency, dated from..to inclusive (ISO dates compare as text). */
    fun flow(type: String, side: Side, currency: String, from: String, to: String = "9999-12-31"): Long =
        (byKind[Triple(type, side.name, currency)] ?: emptyList()).filter { live(it) && it.entryDate >= from && it.entryDate <= to }
            .sumOf { it.amountMinor }

    /** Customers whose balance is above zero in at least one currency. */
    fun customersWithBalance(): Int = partiesOf(Side.RECEIVABLE).count { p -> currencies.any { balance(p.id, Side.RECEIVABLE, it) > 0 } }
    fun suppliersWithBalance(): Int = partiesOf(Side.PAYABLE).count { p -> currencies.any { balance(p.id, Side.PAYABLE, it) > 0 } }

    /** Currencies that have any entry, in the shop's order; falls back to the shop currencies when empty. */
    fun activeCurrencies(): List<String> = currencies.filter { c -> entries.any { it.currency == c } }.ifEmpty { currencies }

    /**
     * Age of what is still owed on one side in one currency, in four buckets: 0-30, 31-60, 61-90, over 90 days.
     * Estimate: per person, payments are taken off the oldest debts first (same rule as payment allocation, spec screen 12).
     */
    fun aging(side: Side, currency: String, today: java.time.LocalDate): List<Long> {
        val b = LongArray(4)
        for (p in partiesOf(side)) for ((date, open) in openDebts(p.id, side, currency)) {
            b[CollectionReminders.bucketOf(java.time.temporal.ChronoUnit.DAYS.between(safeDate(date), today)).ordinal] += open
        }
        return b.toList()
    }

    class AgingCustomer(val partyId: String, val name: String, val amountMinor: Long, val maxDays: Long)
    class AgingBucketDetail(val amountMinor: Long, val customers: List<AgingCustomer>)
    class AgingReport(val buckets: List<AgingBucketDetail>, val totalMinor: Long, val totalCustomers: Int)

    /** Detailed debt aging per bucket (0-30, 31-60, 61-90, >90) including distinct customer counts and customer breakdown. */
    fun agingReport(side: Side, currency: String, today: java.time.LocalDate): AgingReport {
        val amounts = LongArray(4)
        val perBucket = Array(4) { LinkedHashMap<String, Pair<Long, Long>>() }
        val names = HashMap<String, String>()
        val distinctParties = HashSet<String>()
        for (p in partiesOf(side)) {
            val open = openDebts(p.id, side, currency)
            if (open.isEmpty()) continue
            distinctParties += p.id
            names[p.id] = p.name
            for ((date, amt) in open) {
                val days = java.time.temporal.ChronoUnit.DAYS.between(safeDate(date), today).coerceAtLeast(0L)
                val idx = CollectionReminders.bucketOf(days).ordinal
                amounts[idx] += amt
                val prev = perBucket[idx][p.id]
                perBucket[idx][p.id] = if (prev == null) amt to days else (prev.first + amt) to maxOf(prev.second, days)
            }
        }
        val details = (0..3).map { i ->
            val list = perBucket[i].entries
                .map { (id, v) -> AgingCustomer(id, names[id].orEmpty(), v.first, v.second) }
                .sortedByDescending { it.amountMinor }
            AgingBucketDetail(amounts[i], list)
        }
        return AgingReport(details, amounts.sum(), distinctParties.size)
    }

    /**
     * What is still open per debt (date, amount) for one account. One rule for aging, Collection, reminders and the overdue filter:
     * stored allocation rows say exactly which debt each payment covered (they win first), and only the unallocated remainder
     * (payments minus their stored rows: an overpayment, a partial allocation, or old data written before rows existed) spreads
     * over what stays open, oldest first by (entryDate, id) — the same order the write path allocates. With no stored rows at
     * all the remainder is the whole payment total, so old data reads exactly as before; there is no second rule to hide.
     */
    fun openDebts(partyId: String, side: Side, currency: String): List<Pair<String, Long>> {
        val es = (byAccount[Triple(partyId, side.name, currency)] ?: emptyList()).filter { live(it) }
        val payIds = HashSet<String>();
        var paidTotal = 0L
        for (e in es) if (e.type == "PAYMENT") { payIds += e.id; paidTotal += e.amountMinor }
        var allocatedFrom = 0L
        for (id in payIds) allocatedFrom += allocFromByPayment[id] ?: 0L
        val remainder = (paidTotal - allocatedFrom).coerceAtLeast(0L)
        val rows = es.filter { it.type == "DEBT" }.map {
            CollectionReminders.FifoDebt(it.id, it.entryDate, it.amountMinor - (allocToByDebt[it.id] ?: 0L))
        }
        return CollectionReminders.fifoOpen(rows, remainder)
    }

    /** Repayment habit of one customer in one currency (draft rules in RepaymentBadge; owner approved the numbers). Computed from the live ledger each time, nothing stored. */
    class Repayment(val habit: app.qayyid.domain.RepaymentBadge.Habit, val state: app.qayyid.domain.RepaymentBadge.State?, val oldestOpenDays: Long?)

    fun repayment(partyId: String, currency: String, today: java.time.LocalDate): Repayment {
        val es = (byAccount[Triple(partyId, Side.RECEIVABLE.name, currency)] ?: emptyList()).filter { live(it) }
        fun toEntry(e: LedgerEntryEntity) = app.qayyid.domain.RepaymentBadge.Entry(e.id, safeDate(e.entryDate), e.amountMinor)
        val ids = es.mapTo(HashSet()) { it.id }
        val allocs = allocations.filter { it.voidedAt == null && it.debtEntryId in ids && it.paymentEntryId in ids }
            .map { app.qayyid.domain.RepaymentBadge.Alloc(it.debtEntryId, it.paymentEntryId, it.amountMinor) }
        val habit = app.qayyid.domain.RepaymentBadge.habit(es.filter { it.type == "DEBT" }.map(::toEntry), es.filter { it.type == "PAYMENT" }.map(::toEntry), allocs, today)
        val open = openDebts(partyId, Side.RECEIVABLE, currency)
        val days = open.firstOrNull()?.let { app.qayyid.domain.RepaymentBadge.ageDays(safeDate(it.first), today) }
        return Repayment(habit, app.qayyid.domain.RepaymentBadge.state(habit, days), days)
    }

    /** One customer's open debt in one currency, with the age in days of the oldest unpaid debt. */
    class CollectionItem(val partyId: String, val name: String, val phone: String?, val currency: String, val openMinor: Long, val oldestDays: Long)

    /**
     * Customers who still owe money, oldest unpaid debt first (owner: collection by debt age, Telegram 33059627; no due dates).
     * Same estimate as [aging]: payments are taken off the oldest debts first.
     */
    fun collection(today: java.time.LocalDate): List<CollectionItem> {
        val out = ArrayList<CollectionItem>()
        for (p in partiesOf(Side.RECEIVABLE)) for (c in currencies) {
            val open = openDebts(p.id, Side.RECEIVABLE, c)
            if (open.isEmpty()) continue
            out += CollectionItem(p.id, p.name, p.phone, c, open.sumOf { it.second }, java.time.temporal.ChronoUnit.DAYS.between(safeDate(open.first().first), today))
        }
        return out.sortedByDescending { it.oldestDays }
    }

    fun recent(limit: Int): List<LedgerEntryEntity> = entries.asReversed().take(limit)
    fun entry(id: String) = entries.firstOrNull { it.id == id }
    fun reversalOf(id: String) = entries.firstOrNull { it.reversesEntryId == id }
}

/** Blocking data access for the UI. Call from Dispatchers.IO. */
class Store(private val db: QayyidDatabase) {
    private val repo = LedgerRepository(db)
    private val dao = db.ledgerDao()

    fun snapshot(): Snapshot {
        lateinit var s: Snapshot
        db.runInTransaction {
            s = Snapshot(dao.business(), dao.allCurrencies().filter { it.enabled }.map { it.code },
                dao.allParties(), dao.allEntries(), dao.allAllocations())
        }
        return s
    }

    fun setup(name: String, country: String, currencies: List<String>) = repo.setupBusiness(name, country, currencies)

    /** Free plan: the 31st customer is refused (D-11). Suppliers and existing customers are never blocked. */
    fun addParty(name: String, phone: String?, customer: Boolean, supplier: Boolean): Result<String> {
        if (customer && !Entitlement.canAddCustomer(dao.allParties().count { it.isCustomer && it.archivedAt == null }))
            return Result.Err(app.qayyid.domain.LedgerError.FreeLimitReached)
        return repo.addParty(name.trim(), phone?.trim()?.ifEmpty { null }, customer, supplier)
    }

    fun addDebt(partyId: String, side: Side, currency: String, amount: Long, note: String?, date: String = today()): Result<LedgerEntryEntity> {
        repo.useCurrency(currency)
        return repo.recordDebt(partyId, side, currency, Minor(amount), date, description = note?.trim()?.ifEmpty { null })
    }

    /** Payment, allocated to the oldest open debts first (spec screen 12); the rest stays unallocated. */
    fun addPayment(partyId: String, side: Side, currency: String, amount: Long, note: String?, date: String = today()): Result<LedgerEntryEntity> {
        repo.useCurrency(currency)
        var left = amount
        val allocs = LinkedHashMap<String, Minor>()
        for (d in dao.activeEntries(partyId, side.name, currency, "DEBT").sortedWith(compareBy({ it.entryDate }, { it.id }))) { // oldest by date, not by insert order
            if (left <= 0) break
            val open = d.amountMinor - dao.allocatedToDebt(d.id)
            if (open <= 0) continue
            val take = minOf(open, left)
            allocs[d.id] = Minor(take); left -= take
        }
        return repo.recordPayment(partyId, side, currency, Minor(amount), date, allocs, note?.trim()?.ifEmpty { null })
    }

    fun changeCountry(code: String) = repo.changeCountry(code)

    fun cancel(entryId: String) = repo.reverse(entryId, today())

    /** Note edit (D-3): audited in the repo with old and new value. A blank note clears it. */
    fun editNote(entryId: String, text: String?) = repo.editNote(entryId, text?.trim()?.ifEmpty { null })

    /** Date edit (D-3): audited in the repo. Amount, currency and party can never be edited. */
    fun editEntryDate(entryId: String, date: String) = repo.editEntryDate(entryId, date)

    private fun today() = LocalDate.now().toString()
}
