package app.qayyid.database

import app.qayyid.domain.References

/**
 * The one order for ledger rows, wherever the book reads a sequence of them: the entry date, then the moment the row was
 * written, then the reference read as a number where it can be ([References]). The random id is last, so the order stays
 * total even when two phones wrote the same reference from their own counters. The id travels with the row, so both
 * phones still agree on the result.
 */
val entryOrder: Comparator<LedgerEntryEntity> =
    compareBy<LedgerEntryEntity>({ it.entryDate }, { it.createdAt })
        .thenBy(References.order) { it.reference }
        .thenBy { it.id }
