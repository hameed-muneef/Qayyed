package app.qayyid.data

import app.qayyid.domain.PersonSearch
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.PriorityQueue

enum class CashItemStatus { ACTIVE, CANCELLED }

data class CashbookFilter(
    val kind: CashKind? = null,
    val category: String? = null,
    val currency: String? = null,
    val source: CashSource? = null,
    val status: CashItemStatus? = null,
    val fromIso: String? = null,
    val toIso: String? = null,
    val query: String = "",
    val amountMinor: Long? = null,
    val transactionType: String? = null,
)

object CashbookFiltering {
    fun apply(items: List<CashItem>, filter: CashbookFilter): List<CashItem> = items.filter { item ->
        (filter.kind == null || item.kind == filter.kind) &&
            (filter.category == null || item.category == filter.category) &&
            (filter.currency == null || item.currency == filter.currency) &&
            (filter.source == null || item.source == filter.source) &&
            (filter.status == null || (filter.status == CashItemStatus.CANCELLED) == item.cancelled) &&
            (filter.fromIso == null || item.dateIso >= filter.fromIso) &&
            (filter.toIso == null || item.dateIso <= filter.toIso) &&
            (filter.amountMinor == null || item.amountMinor == filter.amountMinor) &&
            (filter.transactionType == null || item.transactionType == filter.transactionType) &&
            matchesText(item, filter.query)
    }

    private fun matchesText(item: CashItem, query: String): Boolean {
        val q = PersonSearch.normalize(query)
        if (q.isEmpty()) return true
        return listOfNotNull(
            item.category,
            item.note,
            item.partyName,
            item.reference,
            item.transactionType,
            item.dateIso,
            item.currency,
            item.amountMinor.toString(),
        ).any { PersonSearch.normalize(it).contains(q) }
    }
}

/**
 * The cashbook's calendar week, in one place: every cashbook period that says "this week" starts on [START].
 *
 * The owner's decision (13 Dec 2026): Saturday through Friday. Changing the week start is this one line and nothing else.
 * A rolling window is not a calendar week and must not read this constant: a "last 7 days" period stays 7 days back from
 * today whatever [START] says.
 */
object CashbookWeek {
    /** Saturday, by the owner's decision of 13 Dec 2026. */
    val START: DayOfWeek = DayOfWeek.SATURDAY

    /** The first day of the calendar week [day] falls in, counting back to [START]. */
    fun startOf(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(START))
}

enum class CashCloseStatus { BALANCED, SHORTAGE, SURPLUS }

data class CashCloseRevision(
    val revision: Int,
    val closedAt: Long,
    val expectedBalanceMinor: Long,
    val incomeMinor: Long,
    val expenseMinor: Long,
    val customerCollectionsMinor: Long,
    val supplierPaymentsMinor: Long,
    val countedMinor: Long,
    /** Positive is surplus; negative is shortage. */
    val differenceMinor: Long,
    val status: CashCloseStatus,
    val note: String?,
    val correctionReason: String?,
    val transactionFingerprint: String,
)

data class CashbookClosing(
    val dateIso: String,
    val currency: String,
    val revisions: List<CashCloseRevision>,
) {
    val latest: CashCloseRevision get() = revisions.last()
}

/**
 * A day's close, in parts, for one currency: what the day opened with, what came in, what went out, the signed movement, and what it
 * closed with. Nothing is converted and nothing crosses a currency: every figure is in [currency] and comes from that currency's own
 * live rows.
 *
 * closing = opening + inflow - outflow, and opening is every live row dated before the day. This is the same arithmetic the stored
 * close already used for its expected balance, said out loud, so the card can name the parts instead of showing one figure.
 */
data class DayCloseParts(
    val currency: String,
    val dateIso: String,
    val openingMinor: Long,
    val inflowMinor: Long,
    val outflowMinor: Long,
    val movementMinor: Long,
    val closingMinor: Long,
)

object CashbookDayRules {
    fun parts(items: List<CashItem>, dateIso: String, currency: String): DayCloseParts {
        val live = items.filter { it.currency == currency && !it.cancelled }
        val before = live.filter { it.dateIso < dateIso }
        val day = live.filter { it.dateIso == dateIso }
        fun signed(list: List<CashItem>) = list.fold(0L) { total, item ->
            Math.addExact(total, if (item.kind == CashKind.INCOME) item.amountMinor else -item.amountMinor)
        }
        val opening = signed(before)
        val inflow = day.filter { it.kind == CashKind.INCOME }.fold(0L) { t2, i -> Math.addExact(t2, i.amountMinor) }
        val outflow = day.filter { it.kind == CashKind.EXPENSE }.fold(0L) { t2, i -> Math.addExact(t2, i.amountMinor) }
        val movement = Math.subtractExact(inflow, outflow)
        return DayCloseParts(currency, dateIso, opening, inflow, outflow, movement, Math.addExact(opening, movement))
    }

    /**
     * The currencies a calendar day needs a close in: every currency with at least one live movement that day. A currency with no
     * movement that day needs no close, and one whose rows were all cancelled needs none either.
     */
    fun currenciesNeedingAClose(items: List<CashItem>, dateIso: String): List<String> =
        items.filter { it.dateIso == dateIso && !it.cancelled }.map { it.currency }.distinct().sorted()

    /**
     * Whether the day is closed as a whole: every currency that needs a close on it has one. A day with one currency closed and
     * another still open is not a closed day, which is what "the day is closed" has to mean now that a book can hold several.
     */
    fun dayFullyClosed(closings: List<CashbookClosing>, items: List<CashItem>, dateIso: String): Boolean? {
        val needed = currenciesNeedingAClose(items, dateIso)
        // A day with no movement is not an open day: the question does not apply, and answering "not closed" would tell the person to go
        // and close a day that has nothing in it (the owner's call, 12 Dec 2026). Null is "no status", not "unclosed".
        if (needed.isEmpty()) return null
        return needed.all { c -> closings.any { it.dateIso == dateIso && it.currency == c } }
    }
}

/** The four periods the cashbook summary names. Each one is the current period and ends today: no period runs into the future. */
enum class CashbookSummaryPeriod {
    TODAY, WEEK, MONTH, YEAR,

    /** Everything up to today. Added on the owner's side's decision of 13 Dec 2026, when the card and the movements list were
     *  given ONE period row: «الكل» is one of its five choices, so the card needs the period the list already had. */
    ALL,
}

/**
 * A period's first and last day as ISO text. The last one is always today, so a row dated later is never inside a period.
 *
 * [fromIso] is null when the period has NO start, which is «الكل» and nothing else: the absence is a state, not a blank string,
 * so a reader cannot mistake "" for a date and no comparison ever depends on "" sorting before every real date.
 */
data class CashbookPeriodBounds(val fromIso: String?, val toIso: String)

/**
 * One currency's inflow, outflow and net over one period. Every figure is in [currency] and comes from that currency's own live
 * rows by their effective date ([CashItem.dateIso]): nothing is converted and no currency is added to another.
 */
data class CashbookPeriodTotals(
    val currency: String,
    val period: CashbookSummaryPeriod,
    val bounds: CashbookPeriodBounds,
    val inflowMinor: Long,
    val outflowMinor: Long,
    val netMinor: Long,
)

/**
 * The period summary that replaced the day close (owner's decision, 13 Dec 2026): today, this week, this month and this year, per
 * currency, each with its inflow, outflow and net.
 *
 * Three rules keep the figures honest:
 * - Only live rows count. A cancelled row is out of its original period; it is not moved to the day it was cancelled.
 * - Every movement is counted once. [CashbookAggregator.unifiedItems] writes one row per manual entry and one row per ledger payment
 *   (`auto_<entryId>`), and this sums that feed. A customer collection or a supplier payment counts because its cash row is there;
 *   the ledger entry behind it is never added a second time, because it is not read here at all.
 * - Which payments move the cashbox at all is [CashPolicy]'s decision, applied when the feed is built (the owner's: every payment
 *   counts, whatever the method, and the ledger records no method). This summary follows the feed and never decides it again, so a
 *   change to that rule changes these figures with it instead of leaving the card disagreeing with the rest of the book.
 * - No period reaches past today. The last day of every period is today, so a movement dated in the future is in no period until
 *   its day comes, and there is no opening balance, no closing balance and no saved snapshot: the figures are read from the rows
 *   each time and nothing is written.
 */
object CashbookPeriodSummaryRules {
    /** The period's first and last day. The current week starts on [CashbookWeek.START], and every period ends today. */
    fun bounds(period: CashbookSummaryPeriod, today: LocalDate): CashbookPeriodBounds = when (period) {
        CashbookSummaryPeriod.TODAY -> CashbookPeriodBounds(today.toString(), today.toString())
        CashbookSummaryPeriod.WEEK -> CashbookPeriodBounds(CashbookWeek.startOf(today).toString(), today.toString())
        CashbookSummaryPeriod.MONTH -> CashbookPeriodBounds(today.withDayOfMonth(1).toString(), today.toString())
        CashbookSummaryPeriod.YEAR -> CashbookPeriodBounds(today.withDayOfYear(1).toString(), today.toString())
        // No start at all, expressed as null: every row up to and including today. The end is inclusive, so a row dated later
        // than today is outside, exactly as the movements list leaves it outside.
        CashbookSummaryPeriod.ALL -> CashbookPeriodBounds(null, today.toString())
    }

    /** One currency's figures for one period. ISO dates compare as text, which is why the bounds are kept as ISO strings. */
    fun totals(items: List<CashItem>, currency: String, period: CashbookSummaryPeriod, today: LocalDate): CashbookPeriodTotals =
        totalsBetween(items, currency, bounds(period, today), period)

    /**
     * One currency's figures between two bounds. This is the shape the card draws: it is handed the same bounds the movements list
     * is handed, so the two cannot disagree about which rows a period holds, and the card owns no period of its own.
     */
    fun totalsBetween(items: List<CashItem>, currency: String, b: CashbookPeriodBounds, period: CashbookSummaryPeriod = CashbookSummaryPeriod.ALL): CashbookPeriodTotals {
        var inflow = 0L
        var outflow = 0L
        for (item in items) {
            if (item.cancelled) continue
            if (item.currency != currency) continue
            val from = b.fromIso
            if ((from != null && item.dateIso < from) || item.dateIso > b.toIso) continue
            if (item.kind == CashKind.INCOME) inflow = Math.addExact(inflow, item.amountMinor)
            else outflow = Math.addExact(outflow, item.amountMinor)
        }
        return CashbookPeriodTotals(currency, period, b, inflow, outflow, Math.subtractExact(inflow, outflow))
    }

    /** [currencies] in the order given, each with its own figures and in its own currency. */
    fun totalsByCurrency(
        items: List<CashItem>,
        currencies: List<String>,
        period: CashbookSummaryPeriod,
        today: LocalDate,
    ): List<CashbookPeriodTotals> = currencies.map { totals(items, it, period, today) }

    /** The same, for the bounds the screen is showing. Nothing is added across currencies: each keeps its own figures. */
    fun totalsByCurrency(
        items: List<CashItem>,
        currencies: List<String>,
        fromIso: String?,
        toIso: String,
    ): List<CashbookPeriodTotals> {
        val b = CashbookPeriodBounds(fromIso, toIso)
        return currencies.map { totalsBetween(items, it, b) }
    }
}

object CashbookClosingRules {
    fun snapshot(
        items: List<CashItem>,
        dateIso: String,
        currency: String,
        countedMinor: Long,
        note: String?,
        closedAt: Long,
        revision: Int,
        correctionReason: String? = null,
    ): CashCloseRevision {
        require(revision > 0) { "closing revision must be positive" }
        require(countedMinor >= 0L) { "counted cash must not be negative" }
        require(closedAt > 0L) { "closing time must be positive" }
        val relevant = items.filter { it.currency == currency && it.dateIso <= dateIso }
        val live = relevant.filterNot { it.cancelled }
        val dayItems = live.filter { it.dateIso == dateIso }
        fun sum(items: List<CashItem>): Long = items.fold(0L) { total, item ->
            Math.addExact(total, item.amountMinor)
        }
        val income = sum(dayItems.filter { it.kind == CashKind.INCOME })
        val expense = sum(dayItems.filter { it.kind == CashKind.EXPENSE })
        val customerCollections = sum(dayItems.filter { it.source == CashSource.AUTO_CUSTOMER })
        val supplierPayments = sum(dayItems.filter { it.source == CashSource.AUTO_SUPPLIER })
        val expected = live.fold(0L) { total, item ->
            Math.addExact(total, if (item.kind == CashKind.INCOME) item.amountMinor else -item.amountMinor)
        }
        val difference = Math.subtractExact(countedMinor, expected)
        return CashCloseRevision(
            revision = revision,
            closedAt = closedAt,
            expectedBalanceMinor = expected,
            incomeMinor = income,
            expenseMinor = expense,
            customerCollectionsMinor = customerCollections,
            supplierPaymentsMinor = supplierPayments,
            countedMinor = countedMinor,
            differenceMinor = difference,
            status = when {
                difference == 0L -> CashCloseStatus.BALANCED
                difference < 0L -> CashCloseStatus.SHORTAGE
                else -> CashCloseStatus.SURPLUS
            },
            note = note?.trim()?.takeIf { it.isNotEmpty() },
            correctionReason = correctionReason?.trim()?.takeIf { it.isNotEmpty() },
            transactionFingerprint = fingerprint(relevant),
        )
    }

    fun isStale(closing: CashbookClosing, items: List<CashItem>): Boolean =
        closing.latest.transactionFingerprint != fingerprint(
            items.filter { it.currency == closing.currency && it.dateIso <= closing.dateIso },
        )

    private fun fingerprint(items: List<CashItem>): String {
        val canonical = items.sortedBy { it.id }.joinToString("\n") { item ->
            listOf(
                item.id, item.kind.name, item.source.name, item.category, item.currency,
                item.amountMinor.toString(), item.dateIso, item.note.orEmpty(),
                item.partyName.orEmpty(), item.linkedEntryId.orEmpty(), item.reference.orEmpty(),
                item.transactionType.orEmpty(), item.cancelled.toString(),
            ).joinToString("\u001F")
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}

data class LedgerSearchResult(
    val id: String,
    val reference: String,
    val partyName: String?,
    val type: String,
    val currency: String,
    val amountMinor: Long,
    val dateIso: String,
    val note: String?,
    val cancelled: Boolean,
)

object AdvancedTransactionSearch {
    fun ledger(
        snapshot: Snapshot,
        filter: CashbookFilter,
        limit: Int = 100,
    ): List<LedgerSearchResult> {
        // An amount with no currency is not a search this can answer: see the filter comment below.
        if (filter.amountMinor != null && filter.currency == null) return emptyList()
        require(limit > 0)
        val parties = snapshot.parties.associateBy { it.id }
        val reversed = snapshot.reversedIds
        val query = PersonSearch.normalize(filter.query)
        val order = compareByDescending<app.qayyid.database.LedgerEntryEntity> { it.entryDate }
            .thenByDescending { it.createdAt }
        val candidates = PriorityQueue(
            minOf(limit, snapshot.entries.size).coerceAtLeast(1),
            order.reversed(),
        )
        snapshot.entries.asSequence()
            .filter { it.type != "REVERSAL" }
            .filter { filter.currency == null || it.currency == filter.currency }
            .filter { filter.fromIso == null || it.entryDate >= filter.fromIso }
            .filter { filter.toIso == null || it.entryDate <= filter.toIso }
            // An exact-amount search needs a currency: the same raw integer is a different amount in every currency, so matching it across
            // currencies returns rows that do not hold the amount asked for. Without one the search refuses rather than ignoring the amount
            // and handing back every row, which would read as "these all hold 2,500".
            .filter { filter.amountMinor == null || it.amountMinor == filter.amountMinor }
            .filter { filter.transactionType == null || it.type == filter.transactionType }
            .filter { filter.kind == null || (
                it.type == "PAYMENT" &&
                    (filter.kind == CashKind.INCOME) == (it.side == app.qayyid.domain.Side.RECEIVABLE.name)
                ) }
            .filter { filter.source == null || when (filter.source) {
                CashSource.MANUAL -> false
                CashSource.AUTO_CUSTOMER -> it.type == "PAYMENT" && it.side == app.qayyid.domain.Side.RECEIVABLE.name
                CashSource.AUTO_SUPPLIER -> it.type == "PAYMENT" && it.side == app.qayyid.domain.Side.PAYABLE.name
            } }
            .filter { filter.status == null || (filter.status == CashItemStatus.CANCELLED) == (it.id in reversed) }
            .filter { query.isEmpty() || listOfNotNull(
                it.reference, it.description, it.entryDate, it.currency, it.amountMinor.toString(),
                parties[it.partyId]?.name,
            ).any { value -> PersonSearch.normalize(value).contains(query) } }
            .forEach { entry ->
                if (candidates.size < limit) candidates.add(entry)
                else if (order.compare(entry, candidates.peek()) < 0) {
                    candidates.remove()
                    candidates.add(entry)
                }
            }
        return candidates.sortedWith(order).map { entry ->
                LedgerSearchResult(
                    id = entry.id,
                    reference = entry.reference,
                    partyName = parties[entry.partyId]?.name,
                    type = entry.type,
                    currency = entry.currency,
                    amountMinor = entry.amountMinor,
                    dateIso = entry.entryDate,
                    note = entry.description,
                    cancelled = entry.id in reversed,
                )
            }
    }
}
