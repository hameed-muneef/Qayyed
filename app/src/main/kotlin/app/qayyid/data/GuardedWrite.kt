package app.qayyid.data

import java.io.OutputStream

/**
 * Writes a finished backup into a document the user picked, without ever leaving a truncated file under a backup name.
 *
 * The picked document cannot be given a part-file sibling (the picker returns one document, not a folder), so the guard
 * works on the document itself: what it held before is kept in memory, the bytes are written and read back, and anything
 * but an exact match puts the old bytes back (a replaced backup) or deletes the document (a new name, which held nothing).
 * A write that throws is undone the same way, and the exception is still thrown after the undo.
 *
 * What this does not cover: the process being killed in the middle of the write, which no code after the kill can undo.
 * The scheduled backup covers that with a part file because it owns its folder.
 */
object GuardedWrite {
    /** True when the document holds exactly [built] at the end; false when it was undone. */
    fun write(
        built: ByteArray,
        open: () -> OutputStream,
        readBack: () -> ByteArray?,
        previous: () -> ByteArray?,
        restore: (ByteArray) -> Unit,
        discard: () -> Unit,
    ): Boolean {
        val old = runCatching { previous() }.getOrNull()?.takeIf { it.isNotEmpty() }
        fun undo() { if (old != null) runCatching { restore(old) } else runCatching { discard() } }
        val ok = try {
            open().use { it.write(built) }
            readBack()?.contentEquals(built) == true
        } catch (e: Throwable) { undo(); throw e }
        if (!ok) undo()
        return ok
    }
}

/**
 * The cashbook a committed restore brought along. It is staged before the swap and handed over after it. If the
 * hand-over cannot even rename the staged file, the file is kept and the failure is remembered, so a later start can try
 * again and a later restore or a back press cannot delete it unapplied.
 */
class StagedCashbook(
    private val staged: java.io.File,
    private val pending: java.io.File,
    private val keptGet: () -> Boolean,
    private val keptSet: (Boolean) -> Unit,
) {
    /** After a committed restore. True when there was no cashbook or it was applied; false when it was not applied (the file is kept). */
    fun handOff(apply: () -> Boolean): Boolean {
        if (!staged.exists()) return true
        if (!staged.renameTo(pending)) { keptSet(true); return false }
        return apply().also { if (it) keptSet(false) }
    }

    /** On start: retries a kept staged file, then applies whatever is pending. */
    fun retry(apply: () -> Boolean): Boolean {
        if (keptGet() && staged.exists() && !pending.exists()) {
            if (!staged.renameTo(pending)) return false
        }
        return apply().also { if (it) keptSet(false) }
    }

    /** Removes the staged file, except one that a failed hand-over kept. */
    fun discard() { if (!keptGet()) staged.delete() }
}
