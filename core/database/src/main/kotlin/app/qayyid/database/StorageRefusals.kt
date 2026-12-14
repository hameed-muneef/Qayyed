package app.qayyid.database

import java.util.concurrent.ConcurrentHashMap

/**
 * Where a write the database refused is reported, per book.
 *
 * The repository turns that refusal into a result ([LedgerRepository.tx]), so nothing throws and nothing reaches the
 * caller's exception path; without this hook the reason would be a value nobody reads. The database module cannot call
 * the app's failure log itself, because the app module is the one that depends on this one, so the app registers a sink
 * for each book at startup.
 *
 * Keyed by the caller's own tag (the app uses the mode key), because one process holds both books: a single callback
 * reassigned whenever a book opens sent a refusal from a background reminder working in one book into the other book's
 * diagnostics. A tag with no listener drops the line rather than guessing whose it was; the refusal is still a result and
 * the write still rolled back.
 */
object StorageRefusals {
    private val listeners = ConcurrentHashMap<String, (Throwable) -> Unit>()

    /** Registers [sink] for refusals that come from the book tagged [tag], replacing whatever that book registered before. */
    fun listen(tag: String, sink: (Throwable) -> Unit) { listeners[tag] = sink }

    /** Removes the listener for [tag]: nothing is reported for that book until it registers again. */
    fun forget(tag: String) { listeners.remove(tag) }

    /**
     * Reports [t] to the listener of [tag]. A listener that throws (its own log cannot be written: a full disk is the case
     * that matters) must never replace the refusal the caller is about to get, so it stays here.
     */
    fun report(tag: String, t: Throwable) {
        try { listeners[tag]?.invoke(t) } catch (_: Exception) { }
    }
}
