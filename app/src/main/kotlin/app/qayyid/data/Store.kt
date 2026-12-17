package app.qayyid.data

import app.qayyid.database.AllocationEntity
import app.qayyid.database.BusinessEntity
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.LedgerRepository
import app.qayyid.database.PartyEntity
import app.qayyid.database.QayyidDatabase
import app.qayyid.database.CurrencyEntity
import app.qayyid.domain.CollectionReminders
import app.qayyid.domain.LedgerError
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import java.time.LocalDate

/**
 * A stored date, or null when it cannot be read.
 *
 * This used to answer TODAY for anything it could not parse, and that invented date was consumed by aging, the aging report, the repayment
 * badge and the collection rows. A damaged row therefore became a debt entered today: it sat in 0-30, never looked overdue, and its amount was
 * counted as if the merchant had written it that morning. Unknown is now its own state: the amount stays in every total, the row lands in a
 * bucket the screen draws, it carries no badge, and the date field says it cannot be read so it can be corrected.
 */
internal fun dateOrNull(s: String): java.time.LocalDate? =
    try { java.time.LocalDate.parse(s) } catch (_: java.time.format.DateTimeParseException) { null }

/** Everything the screens show, read in one consistent pass. Plain data, safe to hold in UI state. */
class Snapshot(
    val business: BusinessEntity?,
    val currencies: List<String>,
    val parties: List<PartyEntity>,
    val entries: List<LedgerEntryEntity>,
    /**
     * Stored payment allocations (active and voided; readers filter voidedAt). A row means a merchant placed that money on
     * that debt by hand, and rows are never re-spread. Empty for an automatic payment (the normal case: it spreads FIFO on
     * read) and on old data written before rows existed.
     */
    val allocations: List<AllocationEntity> = emptyList(),
    /** Every currency row, enabled or not, so the currencies screen can show what was switched off. */
    val allCurrencies: List<CurrencyEntity> = emptyList(),
    /** The display currency as stored (empty = the country currency). Read [displayBase] for the code to use. */
    val fxBase: String = "",
    /** 1 [code] = value / 10^6 of the display currency. A currency missing here has no rate, and shows no equivalent. */
    val fxRates: Map<String, Long> = emptyMap(),
    val fxDates: Map<String, String> = emptyMap(),
) {
    /**
     * Currencies that actually hold data, whatever the enabled list says. Every money surface reads this, so disabling a
     * currency can never hide a balance: the enabled list decides what the pickers offer, and the data decides what is shown.
     */
    val inUseCurrencies: List<String> get() = entries.map { it.currency }.distinct().sorted()

    /** The country currency: what an empty choice means everywhere. */
    val countryCurrencyCode: String get() = app.qayyid.S.countries.firstOrNull { it.first == business?.country }?.third.orEmpty()

    /**
     * The currency every amount is also shown in: the book's choice, else the country currency. A stored code the book no
     * longer offers falls back to the country currency, so a display never points at something nothing converts to.
     */
    val displayBase: String
        get() {
            val chosen = fxBase.ifEmpty { countryCurrencyCode }
            if (chosen.isNotEmpty() && currencies.contains(chosen)) return chosen
            // A stored code the book no longer offers, and a country whose currency this book does not have: changing the country
            // used to point every amount at a currency nothing here holds, with no rate and no total behind it (Fateh, 13 Dec 2026).
            // The fallback is a currency the book really has, and only an empty book falls back to the country's.
            return currencies.firstOrNull() ?: countryCurrencyCode
        }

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

    /**
     * Currencies in which this party has any entry on this side, with the current balance, in [app.qayyid.domain.CurrencyOrder]'s
     * order: the display currency first, then SAR, USD, EUR, then the rest by code. The rows a profile and a debt list show
     * used to come out in ISO order, so AED could sit above the display currency while the cards above them led with it.
     */
    fun balances(partyId: String, side: Side): List<Pair<String, Long>> =
        app.qayyid.domain.CurrencyOrder.of(currencies.filter { sums.containsKey(Triple(partyId, side.name, it)) }, currencyUsage)
            .map { it to balance(partyId, side, it) }

    /** Total per currency for a side. Never summed across currencies. */
    /**
     * Records per currency: the count the currencies screen shows and the one the ordering reads for its most-used slot. Every
     * ledger row counts, a reversal and the row it reverses included - they are records the person made, and the currencies screen
     * already refuses to switch off a currency that holds them.
     */
    val currencyUsage: Map<String, Long> by lazy { entries.groupingBy { it.currency }.eachCount().mapValues { it.value.toLong() } }

    /** [codes] in the app's one order, with this book's own counts behind the most-used slot. */
    fun orderedCurrencies(codes: List<String> = currencies): List<String> =
        app.qayyid.domain.CurrencyOrder.of(codes, currencyUsage)

    fun totals(side: Side): List<Pair<String, Long>> =
        orderedCurrencies().map { c -> c to entries.filter { it.side == side.name && it.currency == c }.sumOf { it.effectMinor } }
            .filter { (c, v) -> v != 0L || entries.any { it.side == side.name && it.currency == c } }

    fun partiesOf(side: Side): List<PartyEntity> =
        parties.filter { it.archivedAt == null && (if (side == Side.RECEIVABLE) it.isCustomer else it.isSupplier) }

    /**
     * The parties this side has archived, newest first. Nothing else on the screens reads them: they are out of every
     * total, count and card, which is why they need their own view to be found and brought back.
     */
    fun archivedParties(side: Side): List<PartyEntity> =
        parties.filter { it.archivedAt != null && (if (side == Side.RECEIVABLE) it.isCustomer else it.isSupplier) }
            .sortedByDescending { it.archivedAt ?: 0L }

    fun entriesOf(partyId: String, side: Side): List<LedgerEntryEntity> =
        (byPartySide[partyId to side.name] ?: emptyList()).asReversed()

    private fun live(e: LedgerEntryEntity) = e.type != "REVERSAL" && e.id !in reversedIds

    /**
     * «آخر حركة» for one person: the newest effective date of any live movement on their account.
     *
     * A reversal is a live movement on its own date, and the entry it reverses is not a movement any more - Fateh's two measures, 12 Dec
     * 2026. The ledger keeps both rows, so this is the rule that reads them: an ordinary row counts unless something reversed it, and a
     * reversal row always counts.
     */
    /**
     * The newest live movement for one person, optionally narrowed to one account: [currency] and [side] scope it to the row the caller is
     * drawing. A collection row is one customer in one currency, so an activity in another currency must not move it - the list sorts and
     * filters on this date, and a payment in a currency the row does not show used to push the row up the list.
     */
    fun lastMovementDate(partyId: String, currency: String? = null, side: Side? = null): String? =
        MovementDates.lastMovement(entries, reversedIds, partyId, currency, side)

    private val reversalDates: Map<String, String> by lazy { entries.filter { it.reversesEntryId != null }.associate { it.reversesEntryId!! to it.entryDate } }
    /** Entries whose cancellation is dated on or before [through]: a cancellation made later was not in the book yet that day. */
    private fun reversedThrough(through: String): Set<String> = reversalDates.filterValues { it <= through }.keys

    /** Sum of non-cancelled entries of a type on a side in one currency, dated from..to inclusive (ISO dates compare as text). */
    fun flow(type: String, side: Side, currency: String, from: String, to: String = "9999-12-31"): Long =
        (byKind[Triple(type, side.name, currency)] ?: emptyList()).filter { live(it) && it.entryDate >= from && it.entryDate <= to }
            .sumOf { it.amountMinor }

    /**
     * Customers who still owe: at least one open debt in at least one currency. This reads the open debts, the same figure
     * the collection list shows, and NOT the net balance: a customer with 500 open and 600 of credit held has a negative net
     * but still owes 500, and the home count must not drop him.
     */
    fun customersWithBalance(): Int = countWithOpenDebts(Side.RECEIVABLE)
    /** Suppliers the shop still owes: at least one open bill. Same rule as customers; credit held with a supplier is not netted off. */
    fun suppliersWithBalance(): Int = countWithOpenDebts(Side.PAYABLE)
    private fun countWithOpenDebts(side: Side): Int =
        partiesOf(side).count { p -> currencies.any { c -> openDebts(p.id, side, c).sumOf { it.second } > 0L } }

    /** Currencies that have any entry, in the shop's order; falls back to the shop currencies when empty. */
    fun activeCurrencies(): List<String> = currencies.filter { c -> entries.any { it.currency == c } }.ifEmpty { currencies }

    /**
     * Age of what is still owed on one side in one currency, in four buckets: 0-30, 31-60, 61-90, over 90 days.
     * Estimate: per person, payments are taken off the oldest debts first (same rule as payment allocation, spec screen 12).
     */
    fun aging(side: Side, currency: String, today: java.time.LocalDate): List<Long> {
        val b = LongArray(4)
        for (p in partiesOf(side)) for ((date, open) in openDebts(p.id, side, currency)) {
            // A date that cannot be read has no age: it is not zero days old, so it is not counted in 0-30 here. Its amount is not lost - the
            // aging report carries it in its own Unknown bucket, and every total that reads the report still includes it.
            val d = dateOrNull(date) ?: continue
            b[CollectionReminders.bucketOf(java.time.temporal.ChronoUnit.DAYS.between(d, today)).ordinal] += open
        }
        return b.toList()
    }

    class AgingCustomer(val partyId: String, val name: String, val amountMinor: Long, val maxDays: Long)
    class AgingBucketDetail(val amountMinor: Long, val customers: List<AgingCustomer>)
    class AgingReport(
        val buckets: List<AgingBucketDetail>,
        /**
         * The money whose debt date cannot be read. It is NOT zero days old and it is not overdue: it is unknown, it is drawn as its own row,
         * and [totalMinor] includes it so no total silently loses an amount the merchant can see on the row.
         */
        val unknown: AgingBucketDetail,
        val totalMinor: Long,
        val totalCustomers: Int,
    )

    /** Detailed debt aging per bucket (0-30, 31-60, 61-90, >90) including distinct customer counts and customer breakdown. */
    fun agingReport(side: Side, currency: String, today: java.time.LocalDate): AgingReport {
        val amounts = LongArray(4)
        val perBucket = Array(4) { LinkedHashMap<String, Pair<Long, Long>>() }
        var unknownAmount = 0L
        val unknownPerParty = LinkedHashMap<String, Long>()
        val names = HashMap<String, String>()
        val distinctParties = HashSet<String>()
        for (p in partiesOf(side)) {
            val open = openDebts(p.id, side, currency)
            if (open.isEmpty()) continue
            distinctParties += p.id
            names[p.id] = p.name
            for ((date, amt) in open) {
                val d = dateOrNull(date)
                if (d == null) {
                    // Unknown, not young: the amount goes to its own bucket and stays in the total.
                    unknownAmount += amt
                    unknownPerParty[p.id] = (unknownPerParty[p.id] ?: 0L) + amt
                    continue
                }
                val days = java.time.temporal.ChronoUnit.DAYS.between(d, today).coerceAtLeast(0L)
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
        val unknown = AgingBucketDetail(
            unknownAmount,
            unknownPerParty.entries.map { (id, v) -> AgingCustomer(id, names[id].orEmpty(), v, -1L) }.sortedByDescending { it.amountMinor },
        )
        // The total includes the unknown bucket: a total that is short by an amount the merchant can see on a row is worse than one that says
        // plainly that some of it has no date.
        return AgingReport(details, unknown, amounts.sum() + unknownAmount, distinctParties.size)
    }

    /**
     * What is still open per debt (date, amount) for one account. One rule for aging, Collection, reminders and the overdue filter:
     * a live allocation row says exactly which debt the merchant put that money on, and rows are never re-spread; a payment
     * with NO live rows is automatic and its whole amount spreads over what stays open, oldest first by (entryDate, id).
     * So an automatic payment follows the debt order as it is now, not as it was the day it was written: insert a debt dated
     * earlier, or edit a debt's date, and the spread follows with nothing rewritten. A manual payment's unallocated part is
     * credit: it does not spill onto other debts. Conservation still holds exactly: balance = open debts - credit, because
     * every payment is either rows plus credit, or pool, and the pool is spent on the debts in front of it.
     */
    fun openDebts(partyId: String, side: Side, currency: String): List<Pair<String, Long>> {
        val es = (byAccount[Triple(partyId, side.name, currency)] ?: emptyList()).filter { live(it) }
        // A payment with live rows is the merchant's own instruction: those rows are its coverage, and whatever it has
        // left over is credit, not money to spread elsewhere. A payment with no live rows is automatic: its whole amount
        // joins the pool and spreads over the debts as they stand NOW, so a debt inserted later with an earlier date, or
        // a debt whose date is edited, takes its place in the order without a single row being rewritten. Void the last
        // live row of a payment and it is automatic again, because that is what the merchant withdrawing it means.
        var pool = 0L
        for (e in es) if (e.type == "PAYMENT" && (allocFromByPayment[e.id] ?: 0L) == 0L) pool += e.amountMinor
        return openDebtsDetailed(partyId, side, currency).map { it.date to it.amountMinor }
    }

    /** The same spread as [openDebts], keeping each open debt's id and due date so the reminder can key off it. */
    fun openDebtsDetailed(partyId: String, side: Side, currency: String): List<CollectionReminders.FifoOpen> {
        val es = (byAccount[Triple(partyId, side.name, currency)] ?: emptyList()).filter { live(it) }
        var pool = 0L
        for (e in es) if (e.type == "PAYMENT" && (allocFromByPayment[e.id] ?: 0L) == 0L) pool += e.amountMinor
        val rows = es.filter { it.type == "DEBT" }.map {
            CollectionReminders.FifoDebt(it.id, it.entryDate, it.amountMinor - (allocToByDebt[it.id] ?: 0L),
                it.createdAt, it.reference, it.dueDate)
        }
        return CollectionReminders.fifoOpenDetailed(rows, pool)
    }

    /** Repayment habit of one customer in one currency (draft rules in RepaymentBadge; owner approved the numbers). Computed from the live ledger each time, nothing stored. */
    class Repayment(val habit: app.qayyid.domain.RepaymentBadge.Habit, val state: app.qayyid.domain.RepaymentBadge.State?, val oldestOpenDays: Long?)

    fun repayment(partyId: String, currency: String, today: java.time.LocalDate): Repayment {
        val es = (byAccount[Triple(partyId, Side.RECEIVABLE.name, currency)] ?: emptyList()).filter { live(it) }
        // An entry whose date cannot be read cannot be placed on the habit's timeline, so it is left out of the history rather than being
        // dated today; if that leaves no history, the badge already says there is none.
        fun toEntryOrNull(e: LedgerEntryEntity): app.qayyid.domain.RepaymentBadge.Entry? =
            dateOrNull(e.entryDate)?.let { app.qayyid.domain.RepaymentBadge.Entry(e.id, it, e.amountMinor, e.createdAt, e.reference) }
        val ids = es.mapTo(HashSet()) { it.id }
        val allocs = allocations.filter { it.voidedAt == null && it.debtEntryId in ids && it.paymentEntryId in ids }
            .map { app.qayyid.domain.RepaymentBadge.Alloc(it.debtEntryId, it.paymentEntryId, it.amountMinor) }
        // Same split as openDebts: a manual payment's rows are its whole story (its leftover is credit, so the replay
        // gets no amount for it), an automatic payment replays in full, which is exactly how openDebts spreads it.
        val payments = es.filter { it.type == "PAYMENT" }.map { p ->
            if ((allocFromByPayment[p.id] ?: 0L) > 0L)
                dateOrNull(p.entryDate)?.let { app.qayyid.domain.RepaymentBadge.Entry(p.id, it, 0L, p.createdAt, p.reference) }
            else toEntryOrNull(p)
        }.filterNotNull()
        val habit = app.qayyid.domain.RepaymentBadge.habit(es.filter { it.type == "DEBT" }.mapNotNull(::toEntryOrNull), payments, allocs, today)
        val open = openDebtsDetailed(partyId, Side.RECEIVABLE, currency)
        // The badge measures the debt the merchant set a day for from that day, the same clock the reminder runs on; a debt
        // with no due date keeps counting from the day it was written.
        // An unreadable date has no age: days stays null, state() answers null, and the row draws no badge at all. It must not borrow
        // «بدون سجل», which says something different and true - that there is no payment history to judge from.
        val days = open.firstOrNull()?.let { first ->
            dateOrNull(first.due ?: first.date)?.let { app.qayyid.domain.RepaymentBadge.ageDays(it, today) }
        }
        return Repayment(habit, app.qayyid.domain.RepaymentBadge.state(habit, days), days)
    }

    /**
     * The customer's prepaid balance in one currency, computed here from the snapshot's own rows by the domain rule, so
     * the profile and the ledger cannot disagree. Same inputs the repository feeds it: live debts, live payments, live
     * allocation rows.
     */
    fun wallet(partyId: String, side: Side, currency: String, through: String? = null): app.qayyid.domain.Wallet.State {
        // [through] answers "what did he hold on that date", which is what a period statement needs: a deposit made
        // after the period must not appear in a statement that ends before it.
        val cancelled = if (through == null) reversedIds else reversedThrough(through)
        fun mine(type: String) = entries.filter {
            it.type != "REVERSAL" && it.id !in cancelled && it.partyId == partyId && it.side == side.name && it.currency == currency && it.type == type &&
                (through == null || it.entryDate <= through)
        }
        val debts = mine("DEBT").map {
            app.qayyid.domain.Wallet.Entry(it.id, it.amountMinor, it.entryDate, it.createdAt, it.reference)
        }
        val payments = mine("PAYMENT").map {
            app.qayyid.domain.Wallet.Entry(it.id, it.amountMinor, it.entryDate, it.createdAt, it.reference)
        }
        val payIds = payments.mapTo(HashSet()) { it.id }
        // A placement counts on that date only if it existed then and had not been voided yet. Without this a void made
        // after the period changes a statement the merchant already printed. Created/voided are instants, [through] is
        // a day, so the day ends at the start of the next one in the device's zone.
        val endOfDay = through?.let {
            java.time.LocalDate.parse(it).plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
        // A placement on a debt that is not in this statement (dated after its last day) does not exist yet for it: counting
        // it would shrink the wallet by money that, on that day, was not spent on anything the statement lists.
        val debtIds = debts.mapTo(HashSet()) { it.id }
        val allocs = allocations.filter {
            it.paymentEntryId in payIds && it.debtEntryId in debtIds &&
                (endOfDay == null || it.createdAt < endOfDay) &&
                (it.voidedAt == null || (endOfDay != null && (it.voidedAt ?: 0L) >= endOfDay))
        }
            .map { app.qayyid.domain.Wallet.Alloc(it.paymentEntryId, it.debtEntryId, it.amountMinor) }
        return app.qayyid.domain.Wallet.state(debts, payments, allocs)
    }

    /**
     * What is still owed on one side, per currency: every party's open debts added up (what customers owe, or what the
     * shop still owes its suppliers).
     *
     * This is what the receivables card shows, and it is deliberately NOT [totals]: that figure is the sum of every
     * entry's effect, so a customer's unspent credit (a payment the debts did not use) pulls it down, and one customer's
     * credit ends up netting another customer's debt. A card labelled "what customers owe" must show what they owe; the
     * money the shop is holding for them is its own line ([walletTotals]), and the difference between the two is the
     * net, which is what [totals] already is.
     */
    fun openDebtsTotals(side: Side = Side.RECEIVABLE): List<Pair<String, Long>> {
        return currencies.mapNotNull { c ->
            var total = 0L
            // The same party set the count above the card uses (live parties of the side): an archived party's debts are not in
            // the sum, so the card cannot show three customers over a total that includes a fourth who is put away.
            for (p in partiesOf(side)) {
                if (byAccount[Triple(p.id, side.name, c)].isNullOrEmpty()) continue
                total += openDebts(p.id, side, c).sumOf { it.second }
            }
            if (total > 0L) c to total else null
        }
    }

    /**
     * What the shop is holding for its customers, per currency: every customer's unspent credit added up.
     *
     * This is money the shop owes back, so it stands on its own line and is never folded into the receivable total, and
     * the receivable total is never reduced by it either: a deposit is already a payment inside that figure, and adding
     * the balance on top would count the same money twice. Like the receivable total and the count above the card, this
     * covers the live customers only ([partiesOf]): an archived customer is out of every figure on the cards, so the
     * card, its count and its held line always describe the same people. Within that set, balance = open debts - credit
     * holds for every customer, and WalletSnapshotTest asserts it. The side is a parameter because the payables card
     * asks the same question the other way round: what a supplier is holding for the shop.
     */
    fun walletTotals(side: Side = Side.RECEIVABLE): List<Pair<String, Long>> {
        return currencies.mapNotNull { c ->
            var total = 0L
            for (p in partiesOf(side)) {
                if (byAccount[Triple(p.id, side.name, c)].isNullOrEmpty()) continue
                // The side is the one this function already works on (RECEIVABLE, above): the wallet now takes it explicitly, and
                // this call was the one place the side-aware signature left behind.
                total += wallet(p.id, side, c).total
            }
            if (total > 0L) c to total else null
        }
    }

    /** ISO date of the newest live payment on this account, or null when the customer never paid. The reports column reads this. */
    fun lastPaymentDate(partyId: String, side: Side, currency: String): String? =
        (byAccount[Triple(partyId, side.name, currency)] ?: emptyList())
            .filter { live(it) && it.type == "PAYMENT" }
            .maxOfOrNull { it.entryDate }

    /**
     * One customer account in one currency on the collection list. [openMinor] is the balance (positive owes, zero settled,
     * negative overpaid), [oldestDays] is the age of the oldest unpaid debt (-1 when nothing is open), and the last three
     * fields carry what the approved filter sorts and filters on.
     */
    class CollectionItem(
        val partyId: String,
        val name: String,
        val phone: String?,
        val currency: String,
        /** His open debts. */
        val openMinor: Long,
        /** Money the shop holds for him, on its own line, never folded into [openMinor]. */
        val heldMinor: Long = 0L,
        val oldestDays: Long,
        val lastPaymentDays: Long? = null,
        val lastActivityDate: String = "",
        val txCount: Int = 0,
        /** The open debts with their own dates, for the one late rule (CollectionRule): due date first, age when there is none. */
        val openDebts: List<app.qayyid.domain.CollectionFilter.Row.OpenDebt> = emptyList(),
    )

    /**
     * Customers who still owe money, oldest unpaid debt first (owner: collection by debt age; no due dates).
     * Same estimate as [aging]: payments are taken off the oldest debts first.
     */
    fun collection(today: java.time.LocalDate): List<CollectionItem> =
        collection(today, app.qayyid.domain.CollectionFilter.Filter(status = app.qayyid.domain.CollectionFilter.Status.OWES))

    /**
     * Every customer account that has any live entry, as the collection filter sees it: one row per (customer, currency),
     * carrying the balance, the age of the oldest unpaid debt, the last payment and the newest entry. Customers whose
     * entries were all cancelled, and archived customers, have no row.
     */
    fun collectionRows(today: java.time.LocalDate): List<app.qayyid.domain.CollectionFilter.Row> {
        val out = ArrayList<app.qayyid.domain.CollectionFilter.Row>()
        for (p in partiesOf(Side.RECEIVABLE)) for (c in currencies) {
            val es = (byAccount[Triple(p.id, Side.RECEIVABLE.name, c)] ?: emptyList()).filter { live(it) }
            if (es.isEmpty()) continue
            val open = openDebts(p.id, Side.RECEIVABLE, c)
            // What he owes is his open debts. A credit the shop holds for him is not a payment against a debt that does
            // not exist, so it is carried separately and shown on its own line beside this figure.
            val owed = open.sumOf { it.second }
            val held = (owed - balance(p.id, Side.RECEIVABLE, c)).coerceAtLeast(0L)
            // Ages come from the dates that can be read. A row whose only date is damaged has no age here (-1 is the existing "none"), and it
            // never reads as late: the late rule itself already ignores a date it cannot parse (CollectionRule:31-34).
            val oldestDays = open.mapNotNull { (date, _) -> dateOrNull(date)?.let { d -> java.time.temporal.ChronoUnit.DAYS.between(d, today) } }.maxOrNull() ?: -1L
            // Each open debt with its own dates: the age above says how old the money is, this says whether any of it is late.
            val openWithDates = openDebtsDetailed(p.id, Side.RECEIVABLE, c)
                .map { app.qayyid.domain.CollectionFilter.Row.OpenDebt(it.date, it.due) }
            val lastPayment = es.filter { it.type == "PAYMENT" }.maxOfOrNull { it.entryDate }
            out += app.qayyid.domain.CollectionFilter.Row(
                partyId = p.id, name = p.name, currency = c,
                openMinor = owed,
                heldMinor = held,
                oldestDays = oldestDays,
                lastPaymentDays = lastPayment?.let { p -> dateOrNull(p)?.let { d -> java.time.temporal.ChronoUnit.DAYS.between(d, today) } },
                lastActivityDate = lastMovementDate(p.id, c, Side.RECEIVABLE).orEmpty(),
                txCount = es.size,
                openDebts = openWithDates,
            )
        }
        return out
    }

    /** The collection list for one filter, in the filter's own order. */
    fun collection(today: java.time.LocalDate, filter: app.qayyid.domain.CollectionFilter.Filter): List<CollectionItem> {
        val rows = collectionRows(today)
        return app.qayyid.domain.CollectionFilter.apply(rows, filter).map { r ->
            CollectionItem(r.partyId, r.name, partyById[r.partyId]?.phone, r.currency, r.openMinor, r.heldMinor, r.oldestDays,
                r.lastPaymentDays, r.lastActivityDate, r.txCount, r.openDebts)
        }
    }

    /**
     * The live payments that have a row on this debt. A debt with rows cannot be reversed (the ledger refuses it, because
     * voiding it would leave money pointing at nothing), so this is the list a merchant has to deal with first: reverse
     * the payment, and the debt becomes reversible. It is the data behind the refusal's way out.
     */
    fun paymentsAgainstDebt(debtId: String): List<LedgerEntryEntity> {
        val ids = allocations.filter { it.voidedAt == null && it.debtEntryId == debtId }.mapTo(HashSet()) { it.paymentEntryId }
        return entries.filter { it.id in ids && live(it) }
    }

    fun recent(limit: Int): List<LedgerEntryEntity> = entries.asReversed().take(limit)
    fun entry(id: String) = entries.firstOrNull { it.id == id }
    fun reversalOf(id: String) = entries.firstOrNull { it.reversesEntryId == id }
}

/**
 * Blocking data access for the UI. Call from Dispatchers.IO.
 *
 * [mode] is the book this store reads and writes, and it is carried HERE, not passed alongside: the shared box's guard checks it, so a store
 * built for the personal book cannot be handed to a business-only path and write box rows into the wrong book.
 */
class Store(private val db: QayyidDatabase, val mode: Mode) {
    // The tag is the book's own: a refusal this store's writes meet is filed in THIS book's diagnostics, never the other's.
    private val repo = LedgerRepository(db, bookTag = mode.key)

    /** The book's own clock. The shared box's file header and the backup's stamp are taken from here, so "today" is set once. */
    fun now(): Long = repo.now()
    private val dao = db.ledgerDao()

    /** One row of the edit log, as the screen shows it: who or what changed, the old and new value, and why. */
    class AuditRow(
        val at: Long,
        val action: String,
        /** Customer or other subject name when the row is about one, else the raw id. */
        val subject: String,
        val before: String?,
        val after: String?,
        val reason: String?,
    )

    /** The customer's prepaid balance in one currency, straight from the repository's own rule. */
    fun wallet(partyId: String, side: Side, currency: String) = repo.walletState(partyId, side, currency)

    /** Puts money into the customer's wallet: an ordinary unallocated payment marked as a deposit, same checks as any payment. */
    fun depositToWallet(partyId: String, side: Side, currency: String, amountMinor: Long, date: String) =
        repo.recordWalletDeposit(partyId, side, currency, app.qayyid.domain.Minor(amountMinor), date)

    /**
     * Takes money out of the customer's wallet and puts it on what he owes, oldest debt first, up to [amountMinor] or
     * the open debt, whichever is smaller. Returns how much was placed so the screen can say it.
     */
    fun collectFromWallet(partyId: String, side: Side, currency: String, amountMinor: Long?) =
        repo.collectFromWallet(partyId, side, currency, amountMinor?.let { Minor(it) })

    /** What the wallet placed on this debt when it was written, so the screen can say it rather than guess. */
    fun walletPlacedOn(entryId: String): Long =
        dao.activeAllocationRowsOfDebt(entryId).filter { it.origin == AllocationEntity.ORIGIN_WALLET }.sumOf { it.amountMinor }

    /** One day of this book as the text another phone imports. The file format and the conflict rule live in domain. */
    fun exportBox(boxId: String, deviceId: String, deviceName: String, exportedAt: Long,
                  fromDate: String, toDate: String, fromMillis: Long, toMillis: Long): String =
        repo.exportBox(boxId, deviceId, deviceName, exportedAt, fromDate, toDate, fromMillis, toMillis)

    fun importBox(text: String, expectedBox: String?, deviceId: String, deviceName: String,
                  now: Long = repo.now()) = repo.importBox(text, expectedBox, deviceId, deviceName, now)

    fun ensureBox(boxId: String, name: String, createdHere: Boolean = false) = repo.ensureBox(boxId, name, createdHere)

    /** True when this book made the box rather than joining one by code: a box made here starts with a history that is known. */
    fun boxCreatedHere(boxId: String): Boolean = repo.boxCreatedHere(boxId)
    fun boxes(): List<app.qayyid.database.BoxEntity> = repo.boxes()

    /** The days this book already handed to [boxId]. Read from the book, so a restore or a second phone keeps them. */
    fun boxSentDays(boxId: String): Set<String> = repo.boxSentDays(boxId)

    fun markBoxDaySent(boxId: String, day: String) = repo.markBoxDaySent(boxId, day)

    /**
     * Moves the days this phone kept in its settings into the book, once, for every box the settings know about.
     *
     * The move is the whole point: dropping the keys at upgrade would re-offer days that were already handed off, which is the defect
     * itself. A key is deleted only after its rows are written, and if the write throws, the key stays - losing the record is worse
     * than leaving it where the next start will try again (Fateh, 14 Dec 2026).
     */
    fun importBoxSentDaysFromPrefs(prefs: Prefs): Int =
        app.qayyid.database.BoxSentDaysImport.run(
            byBox = prefs.boxSentDaysByBox(),
            markDay = { boxId, day -> repo.markBoxDaySent(boxId, day) },
            forget = { boxId -> prefs.forgetBoxSentDays(boxId) },
        )
    fun deleteBox(boxId: String) = repo.deleteBox(boxId)

    /**
     * Records a cashbook action in the book's audit log. The cashbook is a separate file that hard-deletes, so this is how a
     * manual add or delete appears in the same log as the ledger's own actions instead of leaving no trace at all.
     */
    fun auditCashbook(action: String, entryId: String, before: String?, after: String?) {
        // The movement and this row are two writes to two stores - the cashbook file and the book's database - so they cannot share one
        // transaction. A transient failure (a busy database, a disk that frees up) is therefore retried once before it is reported: the
        // row is the only trace a manual cash movement leaves, and one lost to a momentary lock is a movement the log cannot explain.
        try {
            repo.auditExternal(action, "cashbook_entry", entryId, before, after)
        } catch (first: Exception) {
            try {
                repo.auditExternal(action, "cashbook_entry", entryId, before, after)
            } catch (second: Exception) {
                second.addSuppressed(first)
                throw second
            }
        }
    }

    /** The newest [limit] audit rows, newest first. Read-only: the log is written by the repository, never here. */
    fun auditLog(limit: Int = 200): List<AuditRow> = dao.auditRecent(limit).map { a ->
        val subject = when (a.entityType) {
            "party" -> dao.party(a.entityId)?.name ?: a.entityId
            else -> a.entityId
        }
        AuditRow(a.at, a.action, subject, a.beforeJson, a.afterJson, a.reason)
    }

    fun snapshot(): Snapshot {
        lateinit var s: Snapshot
        db.runInTransaction {
            val all = dao.allCurrencies()
            s = Snapshot(dao.business(), all.filter { it.enabled }.map { it.code },
                dao.allParties(), dao.allEntries(), dao.allAllocations(),
                allCurrencies = all,
                fxBase = dao.business()?.fxBase.orEmpty())
        }
        // The formatting wrapper needs only the book's display currency. The rates it converts with are the ones typed in
        // this session (SessionRates), never a stored row: the snapshot no longer carries any.
        DisplayRates.set(s.displayBase)
        return s
    }

    fun setup(name: String, country: String, currencies: List<String>) = repo.setupBusiness(name, country, currencies)

    // ---- currency settings and the display currency (book state, so it restores with the book) ----

    /**
     * [cashbookRecords] is the cashbook's count in that currency; the repository adds the ledger's own count itself.
     * No plan check: any book switches on any currency the app knows, with or without a token (owner, 11 Dec 2026; the
     * D-11 split is not enforced until the 300-entry counter is built). What still refuses is the data, in the
     * repository: a currency holding records is never switched off.
     */
    fun setCurrencyEnabled(code: String, enabled: Boolean, cashbookRecords: Int): Result<Unit> =
        if (enabled) repo.enableCurrency(code) else repo.disableCurrency(code, cashbookRecords, countryCurrency())

    fun setDefaultCurrency(code: String) = repo.setDefaultCurrency(code)
    /** The every-open rate cleanup: see [LedgerRepository.clearStoredRates]. Returns how many records went. */
    fun clearStoredRates(): Int = repo.clearStoredRates()

    fun buildBoxFile(box: String, deviceId: String, deviceName: String, exportedAt: Long,
                     fromDate: String, toDate: String, from: Long, to: Long) =
        repo.buildBoxFile(box, deviceId, deviceName, exportedAt, fromDate, toDate, from, to)
    fun applyStamps(stamps: List<app.qayyid.database.LedgerRepository.PendingStamp>) = repo.applyStamps(stamps)

    fun fxRates(): Map<String, Long> = repo.fxRates()
    fun fxDates(): Map<String, String> = repo.fxDates()
    fun setFxRate(code: String, scaled: Long, date: String) = repo.setFxRate(code, scaled, date, countryCurrency())
    fun setFxBase(base: String) = repo.setFxBase(base, countryCurrency())

    /** The country currency of this book, from the same table the UI uses. */
    fun countryCurrency(): String =
        app.qayyid.S.countries.firstOrNull { it.first == dao.business()?.country }?.third.orEmpty()
    fun removeFxRate(code: String) = repo.removeFxRate(code)

    /**
     * One-time move of the rates that used to live in SharedPreferences into the book.
     *
     * The guard is the prefs flag, and it is written only after the import commits. It cannot be a database fact: a
     * restore replaces the database, so a database guard would be wiped by a restore and the stale prefs rates would be
     * imported into the restored book, possibly against a base they were never set for. If the flag is already set
     * nothing happens, whatever the database holds; if the book already has rates the prefs are simply retired.
     */
    fun importFxFromPrefs(prefs: Prefs): Boolean {
        if (prefs.fxImported) return false
        val imported = repo.importFxIfEmpty(prefs.allFxRates(), prefs.allFxDates(), prefs.fxBaseRaw ?: "")
        prefs.fxImported = true // after the transaction, so a crash mid-import retries instead of losing the rates
        return imported
    }

    /**
     * No plan cap: the 31st customer is added like the first on a book with no token (owner, 11 Dec 2026; the D-11 cap
     * is not enforced until the 300-entry counter is built). The name and phone rules in the repository still apply.
     */
    fun addParty(name: String, phone: String?, customer: Boolean, supplier: Boolean): Result<String> =
        repo.addParty(name.trim(), phone?.trim()?.ifEmpty { null }, customer, supplier)

    /** Rename a customer or change his phone. Audited in the repo with the old and the new value. */
    fun editParty(id: String, name: String, phone: String?, reason: String? = null): Result<Unit> = repo.editParty(id, name, phone, reason)

    /** Delete a customer: archived, his history kept. Refused while he still has a balance in any currency. */
    fun deleteParty(id: String, reason: String? = null): Result<Unit> = repo.deleteParty(id, reason)

    /** Bring an archived customer back to the lists. Audited in the repo, with the archived time it undoes. */
    fun restoreParty(id: String, reason: String? = null): Result<Unit> = repo.restoreParty(id, reason)

    fun addDebt(partyId: String, side: Side, currency: String, amount: Long, note: String?, date: String = today(), dueDate: String? = null): Result<LedgerEntryEntity> {
        // A customer who holds credit the merchant placed by hand: his wallet covers the debt as it is saved, the way a
        // prepaid balance works in a shop. Automatic credit needs nothing here, because it already covers the debts as
        // they stand at read time, and placing it by hand would freeze a spread that is meant to follow the debts.
        //
        // This lives at the save path, never in the repository's own write: a debt arriving in a shared-box file must
        // not create placements here, or this phone would hold placements the sending phone does not have.
        // The cover is part of the same transaction as the debt (collectWallet), so neither can be saved without the other.
        // grantMissingRole: the side is the merchant's choice (the chooser asked for it), so a party who does not hold that
        // role yet gains it in the same transaction as the row. Never the other way round: the row is not moved to the side
        // the party already has, which is what made «عليك دين» for a customer land as another debt owed to the shop.
        // The due date is optional and lands in the column that already exists (Entities.kt due_date), so the reminder and the
        // follow-up can key off it when it is set and fall back to age when it is not.
        return repo.recordDebt(partyId, side, currency, Minor(amount), date, due = dueDate?.takeIf { it.isNotBlank() },
            description = note?.trim()?.ifEmpty { null }, collectWallet = true, useCurrency = true, grantMissingRole = true)
    }

    /**
     * Payment. Nothing is spread here, on purpose: a payment with no stored allocation rows is automatic, and an
     * automatic payment spreads FIFO against the debts as they stand at read time ([Snapshot.openDebts]). Writing the
     * spread now would freeze today's order into rows, and a debt added later with an earlier date (or a debt whose date
     * is edited) would find the money already spent on a younger debt: that is how a 120-day debt stayed open while a
     * 6-day one was paid. A manual placement ([LedgerRepository.allocate], [LedgerRepository.replaceAllocations]) writes
     * rows, and stored rows always win over the FIFO spread. So: rows mean manual, no rows mean automatic.
     */
    fun addPayment(partyId: String, side: Side, currency: String, amount: Long, note: String?, date: String = today()): Result<LedgerEntryEntity> {
        return repo.recordPayment(partyId, side, currency, Minor(amount), date, emptyMap(), note?.trim()?.ifEmpty { null }, useCurrency = true, grantMissingRole = true)
    }

    fun changeCountry(code: String) = repo.changeCountry(code)
    fun renameShop(name: String) = repo.renameBusiness(name)

    fun cancel(entryId: String) = repo.reverse(entryId, today())

    /** Note edit (D-3): audited in the repo with old and new value. A blank note clears it. */
    fun editNote(entryId: String, text: String?) = repo.editNote(entryId, text?.trim()?.ifEmpty { null })

    /** Date edit (D-3): audited in the repo. Amount, currency and party can never be edited. */
    fun editEntryDate(entryId: String, date: String) = repo.editEntryDate(entryId, date)

    private fun today() = LocalDate.now().toString()
}

/**
 * The two date measures a person's row can carry, as pure functions over the ledger rows so they can be tested without a Snapshot.
 *
 * «آخر حركة» is the newest effective date of any live movement, and a reversal is a live movement on its own date (Fateh, 12 Dec 2026).
 * «آخر سداد» is the newest effective date of an unreversed payment: a payment that was reversed is not a payment that happened.
 */
object MovementDates {
    /**
     * [currency] and [side] narrow the question to one account when the caller is drawing one account's row; left null they keep the
     * whole-person answer the person list and the scenario suite ask for.
     */
    fun lastMovement(entries: List<LedgerEntryEntity>, reversedIds: Set<String>, partyId: String,
                     currency: String? = null, side: Side? = null): String? =
        entries.filter { it.partyId == partyId }
            .filter { currency == null || it.currency == currency }
            .filter { side == null || it.side == side.name }
            .filter { e -> if (e.type == "REVERSAL") true else e.id !in reversedIds }
            .maxOfOrNull { it.entryDate }

    fun lastPayment(entries: List<LedgerEntryEntity>, reversedIds: Set<String>, partyId: String): String? =
        entries.filter { it.partyId == partyId && it.type == "PAYMENT" && it.id !in reversedIds }
            .maxOfOrNull { it.entryDate }
}
