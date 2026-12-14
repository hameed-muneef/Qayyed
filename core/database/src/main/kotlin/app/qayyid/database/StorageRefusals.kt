package app.qayyid.database

import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

/**
 * Where a write the database refused is reported, per book.
 *
 * The repository turns that refusal into a result ([LedgerRepository.tx]), so nothing throws and nothing reaches the caller's
 * exception path; without this hook the reason would be a value nobody reads. The database module cannot call the app's failure
 * log itself, because the app module is the one that depends on this one, so the app registers a sink for each book at startup.
 *
 * Keyed by the caller's own tag (the app uses the mode key), because one process holds both books: a single callback reassigned
 * whenever a book opened sent a refusal from a background reminder working in one book into the other book's diagnostics.
 *
 * A refusal that arrives before its book has registered a sink is HELD, not dropped. That window is real - startup work, a
 * reminder alarm starting the process, anything that can refuse before a screen exists - and a silent failure is the one thing
 * these buffers exist to prevent. The held line keeps its tag, so [listen] hands it to the right book the moment that book opens,
 * and the attribution the tag buys is never traded away for the guarantee. The queue is bounded per tag: a book that never opens
 * cannot grow it without limit.
 */
object StorageRefusals {
    private val listeners = ConcurrentHashMap<String, (Throwable) -> Unit>()

    /** Refusals that arrived before their book registered, newest last, at most [MAX_PENDING] per tag. */
    private val pending = ConcurrentHashMap<String, ArrayDeque<Throwable>>()
    private const val MAX_PENDING = 10

    /** Registers [sink] for refusals from the book tagged [tag], and hands it anything that arrived before it did. */
    fun listen(tag: String, sink: (Throwable) -> Unit) {
        listeners[tag] = sink
        pending.remove(tag)?.forEach { t -> try { sink(t) } catch (_: Exception) { } }
    }

    /** Removes the listener for [tag] and forgets what was waiting for it: nothing is reported for that book until it registers again. */
    fun forget(tag: String) {
        listeners.remove(tag)
        pending.remove(tag)
    }

    /**
     * Reports [t] to the listener of [tag], or holds it until that book registers one. A listener that throws (its own log cannot be
     * written: a full disk is the case that matters) must never replace the refusal the caller is about to get, so it stays here.
     */
    fun report(tag: String, t: Throwable) {
        val sink = listeners[tag]
        if (sink != null) {
            try { sink(t) } catch (_: Exception) { }
            return
        }
        pending.compute(tag) { _, queue ->
            val q = queue ?: ArrayDeque()
            q.addLast(t)
            while (q.size > MAX_PENDING) q.removeFirst()
            q
        }
        // A listener that registered between the read above and the queue must still get the line: drain it here, so the window
        // between report() and listen() cannot swallow a refusal.
        listeners[tag]?.let { sink2 ->
            pending.remove(tag)?.forEach { x -> try { sink2(x) } catch (_: Exception) { } }
        }
    }
}
