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
/** The document being replaced could not be read, so nothing was written and nothing was deleted. */
class UnreadableDocumentException(cause: Throwable) : java.io.IOException("the document could not be read before writing it", cause)

object GuardedWrite {
    /** True when the document holds exactly [built] at the end; false when it was undone. */
    fun write(
        built: ByteArray,
        open: () -> OutputStream,
        readBack: () -> ByteArray?,
        previous: () -> ByteArray?,
        restore: (ByteArray) -> Unit,
        discard: () -> Unit,
        onUndoFailed: () -> Unit = {},
    ): Boolean {
        // A document we cannot read is a document we must not truncate: a failed read stops here, before a byte is written,
        // so a good backup that cannot be read is never taken for an empty document and then deleted by the undo below.
        // Whatever the read throws, an out-of-memory included, comes back as a failed backup rather than a lost one.
        val old = try { previous()?.takeIf { it.isNotEmpty() } } catch (e: Throwable) { throw UnreadableDocumentException(e) }
        fun undo() {
            // A failed put-back is told to the caller: the file may now be truncated, and "not saved" would hide that.
            if (old != null) runCatching { restore(old) }.onFailure { onUndoFailed() } else runCatching { discard() }
        }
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
/** Thrown when a restore is started while the cashbook of an earlier restore has not been handed over yet. */
class CashbookStillWaitingException : Exception("an earlier restore's cashbook is still waiting")

class StagedCashbook(
    private val staged: java.io.File,
    private val pending: java.io.File,
    private val keptGet: () -> Boolean,
    private val keptSet: (Boolean) -> Unit,
    private val unreadableGet: () -> Boolean = { false },
    private val unreadableSet: (Boolean) -> Unit = {},
    /**
     * Raised by a committed restore right after the database swap is final and before the staged file is renamed, cleared once
     * the cashbook is applied. While it is up, a start applies the staged file even though no rename ever failed, which is the
     * only trace a kill between those two steps leaves. It is not the "own" flag, which is also true after a stage that was
     * never committed.
     */
    private val handoffOpenGet: () -> Boolean = { false },
    private val handoffOpenSet: (Boolean) -> Unit = {},
    /**
     * Raised when a pending file was applied but could not be deleted. While it is up the file is never applied again (that would
     * put an old restore over entries made since), and the next start only retries the delete.
     */
    private val appliedGet: () -> Boolean = { false },
    private val appliedSet: (Boolean) -> Unit = {},
) {
    /**
     * Applies the pending file. A file this phone's key cannot open will not open on a retry either, so the first failure to
     * read it stops the retries: the file is kept (never deleted unread), the flag is set, and true is returned so the
     * cashbook opens with what the phone has. Only a failure to APPLY a file that did read is false, which is worth a retry.
     */
    fun <T> applyPending(read: () -> T, apply: (T) -> Unit, unreadableIsOk: Boolean = true): Boolean {
        if (!pending.exists()) { appliedSet(false); return true }
        if (appliedGet()) { if (pending.delete()) appliedSet(false); return true }
        if (unreadableGet()) return true
        // At start an unreadable file must not block the cashbook, so it answers "nothing to do". In a hand-over it is this
        // restore's own cashbook that cannot be opened, which is a restore that did not apply it and must not read as one.
        val v = try { read() } catch (e: Exception) {
            unreadableSet(true)
            // At start an unreadable file answers "nothing to do"; in a hand-over it is a restore that did not apply its own cash book, and
            // the caller needs a reason to record. Before this it returned false with nothing to say why.
            if (!unreadableIsOk) handOverFailure = HandOverFailure.PENDING_UNREADABLE
            return unreadableIsOk
        }
        return try {
            apply(v)
            // The restore is in. A file that cannot be deleted must not be applied a second time at the next start.
            if (!pending.delete()) appliedSet(true)
            true
        } catch (e: Exception) {
            // The file was read and could not be applied. It is kept for the next start (nothing is deleted here), so this is not a lost
            // cashbook - but it is a restored book running without its cash book until that retry lands, and until now nothing recorded why.
            // The cause is kept for the caller's log; the merchant-facing line is the caller's to choose.
            applyFailure = e
            false
        }
    }

    /** Why the last [applyPending] could not apply the file it read, or null. For the failure log: the merchant's line is the caller's. */
    var applyFailure: Throwable? = null
        private set

    /**
     * Why the last hand-over did not apply the cashbook when nothing was thrown, or null.
     *
     * The two ways this path failed silently before: a rename onto the pending name that returned false, and a pending file that could not be
     * read on the hand-over path, where that is not allowed to pass. Both returned false with no exception and no record, so a restore could
     * put the ledger back, leave the cash book out, and say nothing about why. A closed set of fixed literals: a line built from one carries
     * no value, no path and no file name.
     */
    var handOverFailure: HandOverFailure? = null
        private set

    /** The closed set of reasons a hand-over failed without an exception. */
    enum class HandOverFailure(val code: String) {
        /** The staged file could not be moved onto the pending name. The staged file is kept for the next start. */
        STAGED_NOT_MOVED("handover_staged_not_moved"),

        /** The pending file was there and could not be read, on the hand-over path where an unreadable file must not pass as "nothing to do". */
        PENDING_UNREADABLE("handover_pending_unreadable"),

        /**
         * A retry found a pending file already in place while a staged one was still owed: the earlier restore's file has not been dealt with, so
         * this one cannot be moved in. Named rather than folded into the rename failure, because nothing was attempted.
         */
        PENDING_ALREADY_PRESENT("handover_pending_present"),

        /** A retry found the pending file already marked applied, so moving the staged one in would put it over a file that was never cleared. */
        PENDING_ALREADY_APPLIED("handover_pending_applied"),
    }

    /** A new restore replaces whatever was pending, so an unreadable file from before no longer says anything. */
    fun clearUnreadable() = unreadableSet(false)

    /** After a committed restore. True when there was no cashbook or it was applied; false when it was not applied (the file is kept). */
    fun handOff(apply: () -> Boolean): Boolean {
        handOverFailure = null
        if (!staged.exists()) { handoffOpenSet(false); return true }
        if (!staged.renameTo(pending)) { keptSet(true); handOverFailure = HandOverFailure.STAGED_NOT_MOVED; return false }
        appliedSet(false) // a new restore's file is a new file, whatever happened to the last one
        return apply().also { if (it) { keptSet(false); handoffOpenSet(false) } }
    }

    /** Called by the commit as soon as the swap is final: from here until the cashbook is applied, a start must finish the hand-over. */
    fun markHandoffOpen(stagedByThisRestore: Boolean) { if (stagedByThisRestore && staged.exists()) handoffOpenSet(true) }

    /**
     * On start: retries a kept staged file, then applies whatever is pending. A staged file is only given up when it was applied: if the
     * pending that was applied belonged to an earlier restore (its delete had failed), the staged file is still owed, so it is moved in
     * now and applied too, and the flags that say it is waiting stay up until that has happened.
     */
    fun retry(apply: () -> Boolean): Boolean {
        handOverFailure = null
        val waiting = (keptGet() || handoffOpenGet()) && staged.exists()
        if (waiting && !pending.exists()) {
            // The same fact as in handOff, and it used to return false with nothing recorded: the merchant saw the warning and the ring had no
            // way to say which failure it was.
            if (!staged.renameTo(pending)) { handOverFailure = HandOverFailure.STAGED_NOT_MOVED; return false }
        }
        if (!apply()) return false
        if (waiting && staged.exists()) {
            // The staged file was not the one applied. Its turn comes now that the earlier pending is gone - and each way it cannot come is named,
            // because "returned false with no reason" is what this path used to do.
            if (pending.exists()) { handOverFailure = HandOverFailure.PENDING_ALREADY_PRESENT; return false }
            if (appliedGet()) { handOverFailure = HandOverFailure.PENDING_ALREADY_APPLIED; return false }
            if (!staged.renameTo(pending)) { handOverFailure = HandOverFailure.STAGED_NOT_MOVED; return false }
            appliedSet(false)
            if (!apply()) return false
        }
        keptSet(false); handoffOpenSet(false)
        return true
    }

    /** True while an earlier restore's cashbook is still owed to the phone: its hand-over failed or was cut short. */
    fun isWaiting(): Boolean = keptGet() || handoffOpenGet()

    /** A new restore may not stage while an earlier restore's cashbook is waiting: one waiting cashbook at a time. */
    fun refuseIfWaiting() { if (isWaiting()) throw CashbookStillWaitingException() }

    /**
     * Called only after the merchant has been told that the waiting cashbook will be thrown away and agreed: forgets the waiting
     * cashbook (the staged file, a pending file and every flag), so the new restore can stage. Does nothing when none waits.
     */
    fun discardWaiting() { if (isWaiting()) forget() }

    /**
     * Writes a new restore's staged cashbook. Refuses first while an earlier one is waiting, so the write can never truncate
     * the file that is owed to the phone. Nothing is reset: the flags and the waiting file stay exactly as they were.
     */
    fun stageNew(write: (java.io.File) -> Unit) {
        refuseIfWaiting()
        write(staged)
    }

    /** Removes the staged file, except one that a failed hand-over kept. */
    fun discard() { if (!keptGet() && !handoffOpenGet()) staged.delete() }

    /**
     * Forgets everything an earlier restore left behind: a staged file it could not hand over and a pending file it could
     * not apply. Called by a restore that brings no cashbook of its own, so an older backup's cashbook is never applied to
     * a newer backup's ledger.
     */
    fun forget() { staged.delete(); pending.delete(); keptSet(false); handoffOpenSet(false); appliedSet(false) }
}
