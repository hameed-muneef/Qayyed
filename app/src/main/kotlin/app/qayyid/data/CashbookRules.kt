package app.qayyid.data

import app.qayyid.domain.PersonSearch
import java.security.MessageDigest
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
