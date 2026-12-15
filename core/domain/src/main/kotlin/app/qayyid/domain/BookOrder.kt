package app.qayyid.domain

/**
 * The one order for ledger rows, wherever the book reads a sequence of them: the entry date, then the moment the row was
 * written, then the reference the reader sees ([References]), then the random id so the order stays total even when two
 * phones wrote the same reference from their own counters.
 *
 * It lives here, next to [Entry], because two callers need it and they do not share a row type: the book itself orders
 * stored rows (app.qayyid.database.entryOrder, which holds the same fields on a Room entity) and a statement orders the
 * domain rows it was handed. Both call [compare], so the order on the page and the order in the file cannot drift apart.
 */
object BookOrder {
    fun compare(
        dateA: String, writtenA: Long, referenceA: String, idA: String,
        dateB: String, writtenB: Long, referenceB: String, idB: String,
    ): Int {
        val byDate = dateA.compareTo(dateB)
        if (byDate != 0) return byDate
        val byWritten = writtenA.compareTo(writtenB)
        if (byWritten != 0) return byWritten
        val byReference = References.compare(referenceA, referenceB)
        if (byReference != 0) return byReference
        return idA.compareTo(idB)
    }

    /** [compare] over in-memory rows. A row built by hand (a test, or a record made in this process) carries no written
     *  time and no reference, and then the date and the id decide. */
    val entries: Comparator<Entry> = Comparator { a, b ->
        compare(a.entryDate, a.createdAt, a.reference, a.id, b.entryDate, b.createdAt, b.reference, b.id)
    }
}
