package app.qayyid.ui

import app.qayyid.S
import app.qayyid.data.Snapshot
import app.qayyid.domain.BookSearch

/**
 * The status half of the search: which transactions the search list shows, and the chips that choose it.
 *
 * The amount half was already there - [BookSearch.matchesRecord] reads a number in the query as an exact amount in the record's
 * own currency - but a search could not narrow the records by their state, so "the cancelled one" and "everything still standing"
 * were the same list. The two states are the ledger's own: an entry stands, or a reversal cancelled it. The app never edits or
 * deletes an entry, so there is no third state to offer.
 *
 * The words are the app's existing ones, not new Arabic: the cashbook already names a movement «نشطة» or «ملغاة», and a ledger
 * entry is a movement too.
 */
internal fun searchStatusChips(): List<Triple<String, BookSearch.Status, String>> = listOf(
    Triple("all", BookSearch.Status.ANY, S.filterAll),
    Triple("active", BookSearch.Status.ACTIVE, S.cashStatusActive),
    Triple("cancelled", BookSearch.Status.CANCELLED, S.cashStatusCancelled),
)

/**
 * The records one query finds, narrowed by status.
 *
 * Empty query means no records at all: a book-wide list of every entry is the ledger, not a search. Capped at a hundred, because a
 * search is a way to find a row and the first hundred is enough to do it on a phone.
 *
 * [cancelled] is read from the snapshot's own two facts: a reversal row is a cancellation in itself, and an ordinary row is cancelled
 * when a reversal names it ([Snapshot.reversedIds]). Nothing here decides what a cancellation means; it only reads it.
 */
internal fun searchRecordHits(snap: Snapshot, query: String, status: BookSearch.Status): List<BookSearch.Record> {
    val q = BookSearch.parse(query)
    if (q.isEmpty) return emptyList()
    return snap.entries.asSequence()
        .map { e ->
            BookSearch.Record(
                id = e.id, partyId = e.partyId, partyName = snap.party(e.partyId)?.name.orEmpty(),
                date = e.entryDate, amountMinor = e.amountMinor, currency = e.currency,
                words = e.description.orEmpty(),
                cancelled = e.type == "REVERSAL" || e.id in snap.reversedIds,
            )
        }
        .filter { BookSearch.matchesRecord(it, q) && BookSearch.matchesStatus(it, status) }
        .take(100)
        .toList()
}
