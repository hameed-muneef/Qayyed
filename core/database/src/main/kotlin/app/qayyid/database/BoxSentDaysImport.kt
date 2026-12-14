package app.qayyid.database

/**
 * Moves the days this phone kept in its settings into the book, one box at a time.
 *
 * The move is the whole point: dropping the keys at upgrade would re-offer days that were already handed off, which is the defect
 * itself. A box's key is forgotten only after every one of its days is written; if a write throws, the key stays, because losing the
 * record is worse than leaving it where the next start will try again (Fateh, 14 Dec 2026).
 *
 * The two effects are passed in rather than reached for, so both halves - the key that is dropped and the key that is kept - are a
 * case instead of a claim about code nobody runs in a test.
 */
object BoxSentDaysImport {
    fun run(byBox: Map<String, Set<String>>, markDay: (boxId: String, day: String) -> Unit, forget: (boxId: String) -> Unit): Int {
        var moved = 0
        for ((boxId, days) in byBox) {
            val written = runCatching {
                for (d in days) markDay(boxId, d)
                true
            }.getOrDefault(false)
            if (written) { forget(boxId); moved += days.size }
        }
        return moved
    }
}
