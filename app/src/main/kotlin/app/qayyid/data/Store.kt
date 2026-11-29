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

    fun addParty(name: String, phone: String?, customer: Boolean, supplier: Boolean) =
        repo.addParty(name.trim(), phone?.trim()?.ifEmpty { null }, customer, supplier)

    fun addDebt(partyId: String, side: Side, currency: String, amount: Long, note: String?, date: String = today()) =
        repo.recordDebt(partyId, side, currency, Minor(amount), date, description = note?.trim()?.ifEmpty { null })

    /** Payment, allocated to the oldest open debts first (spec screen 12); the rest stays unallocated. */
    fun addPayment(partyId: String, side: Side, currency: String, amount: Long, note: String?, date: String = today()): Result<LedgerEntryEntity> {
        var left = amount
        val allocs = LinkedHashMap<String, Minor>()
        for (d in dao.activeEntries(partyId, side.name, currency, "DEBT")) {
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
