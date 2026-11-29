package app.qayyid.data

import app.qayyid.database.BusinessEntity
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.LedgerRepository
import app.qayyid.database.PartyEntity
import app.qayyid.database.QayyidDatabase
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
) {
    val reversedIds: Set<String> = entries.mapNotNull { it.reversesEntryId }.toSet()
    private val sums = HashMap<Triple<String, String, String>, Long>()
    init { for (e in entries) sums.merge(Triple(e.partyId, e.side, e.currency), e.effectMinor, Long::plus) }

    fun party(id: String) = parties.firstOrNull { it.id == id }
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
        entries.filter { it.partyId == partyId && it.side == side.name }.asReversed()

    private fun live(e: LedgerEntryEntity) = e.type != "REVERSAL" && e.id !in reversedIds

    /** Sum of non-cancelled entries of a type on a side in one currency, dated from..to inclusive (ISO dates compare as text). */
    fun flow(type: String, side: Side, currency: String, from: String, to: String = "9999-12-31"): Long =
        entries.filter { live(it) && it.type == type && it.side == side.name && it.currency == currency && it.entryDate >= from && it.entryDate <= to }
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
        for (p in partiesOf(side)) {
            val es = entries.filter { live(it) && it.partyId == p.id && it.side == side.name && it.currency == currency }
            var paid = es.filter { it.type == "PAYMENT" }.sumOf { it.amountMinor }
            for (d in es.filter { it.type == "DEBT" }.sortedBy { it.entryDate }) {
                val open = d.amountMinor - minOf(paid, d.amountMinor); paid -= minOf(paid, d.amountMinor)
                if (open <= 0) continue
                val age = java.time.temporal.ChronoUnit.DAYS.between(safeDate(d.entryDate), today)
                b[if (age <= 30) 0 else if (age <= 60) 1 else if (age <= 90) 2 else 3] += open
            }
        }
        return b.toList()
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
            val es = entries.filter { live(it) && it.partyId == p.id && it.side == Side.RECEIVABLE.name && it.currency == c }
            if (es.isEmpty()) continue
            var paid = es.filter { it.type == "PAYMENT" }.sumOf { it.amountMinor }
            var open = 0L; var oldest = -1L
            for (d in es.filter { it.type == "DEBT" }.sortedBy { it.entryDate }) {
                val o = d.amountMinor - minOf(paid, d.amountMinor); paid -= minOf(paid, d.amountMinor)
                if (o <= 0) continue
                open += o
                if (oldest < 0) oldest = java.time.temporal.ChronoUnit.DAYS.between(safeDate(d.entryDate), today)
            }
            if (open > 0) out += CollectionItem(p.id, p.name, p.phone, c, open, oldest)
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
                dao.allParties(), dao.allEntries())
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
        for (d in dao.activeEntries(partyId, side.name, currency, "DEBT").sortedBy { it.entryDate }) { // oldest by date, not by insert order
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

    private fun today() = LocalDate.now().toString()
}
