package app.qayyid.database

import app.qayyid.domain.BookOrder

/**
 * The one order for ledger rows, wherever the book reads a sequence of them: the entry date, then the moment the row was
 * written, then the reference read as a number where it can be ([app.qayyid.domain.References]). The random id is last, so
 * the order stays total even when two phones wrote the same reference from their own counters. The id travels with the row,
 * so both phones still agree on the result.
 *
 * The rule itself is [BookOrder.compare] in core/domain, because a statement orders domain rows and the book orders stored
 * rows: one rule, two row types.
 */
val entryOrder: Comparator<LedgerEntryEntity> = Comparator { a, b ->
    BookOrder.compare(a.entryDate, a.createdAt, a.reference, a.id, b.entryDate, b.createdAt, b.reference, b.id)
}
