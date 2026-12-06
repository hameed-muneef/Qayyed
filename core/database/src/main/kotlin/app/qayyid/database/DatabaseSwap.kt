package app.qayyid.database

import java.io.File

/**
 * A swap could not be finished or undone on disk: a file that must move did not move, or the marker could not be cleared. It extends
 * IllegalStateException so every existing caller that catches that keeps working, and DbKeyProblem.classify turns it into
 * UNFINISHED_RESTORE, the screen that says the book could not be finished opening.
 */
class SwapIncompleteException(
    message: String,
    cause: Throwable? = null,
    /**
     * True only when the swap ITSELF finished and a step after it did not: the files on disk are the restored ones, and the next start clears
     * the leftover marker. The screen says "the restore is done, one last step did not complete" for that shape and "the restore failed" for
     * every other, so the two cannot be told apart by the exception type alone.
     */
    val restoreFinished: Boolean = false,
) : IllegalStateException(message, cause)

/**
 * Replaces the active database files with a verified staged copy. The old files are kept as previous-*
 * for a grace period so a mistaken restore can be undone, and are put back if any step fails. Close both
 * databases first.
 */
object DatabaseSwap {
    private val suffixes = listOf("", "-wal", "-shm", "-journal")
    /**
     * The swap marker's file name. One per database: with a single name for the directory, an interrupted restore of one database and a
     * finished restore of the other would roll the finished one back and leave the half swap alone. Every function below takes the
     * [marker] of the database it acts on. The default is the business database's name, which an existing install already has;
     * the other database passes its own ([markerFor]).
     */
    const val BUSINESS_MARKER = "swap.pending"
    /**
     * One marker name per database. The safety of [finish]'s sweep rests on the character right after the prefix in a database name:
     * "qayyid.db" for business and "qayyid-personal.db" for personal, so "older-previous-qayyid.db" can never be a prefix of the
     * personal copy "older-previous-qayyid-personal.db" and a sweep of one mode can never delete the other mode's undo copy.
     * Any future database name must keep that property, and more strictly: NO database name may extend "qayyid.db", because a name like
     * "qayyid.db-personal" would still have the business name as its prefix and the sweep would become unsafe.
     */
    fun markerFor(active: String, businessDb: String = "qayyid.db") = if (active == businessDb) BUSINESS_MARKER else "swap.pending.$active"

    /**
     * One grace marker per undo copy: previous-<db>.grace holds the restore time in epoch milliseconds. It governs the
     * main file and its -wal, -shm and -journal sidecars together, so the set is kept and dropped as one. (File times are
     * not used when a marker exists: each sidecar had its own time, a copy or a clock change can move them, and the -wal
     * can hold committed data that is not in the main file yet.) The marker travels with the set: older-*, rollback.
     */
    private const val GRACE = ".grace"

    /**
     * The database key file that goes with the database, kept in another directory (no-backup storage). Only a recovery restore
     * (the old key is lost) brings a [staged] key; then the swap moves [active] to [previous] and [staged] to [active] together with the
     * database files, and the marker says "key" so an interrupted swap puts the key back too. A normal restore never touches [active].
     * [older] is where an earlier undo key is set aside, as for the database files.
     */
    class Companion(val active: File, val staged: File, val previous: File) {
        val older: File get() = File(previous.parentFile, "older-" + previous.name)
    }
    /** Marker written when the swap moves the database key and the database it replaces had one: the key is put back on rollback. */
    private const val KEY_FLAG = "key"
    /**
     * Marker written when the swap moves a staged key into place while there was NO active key: the lost-key recovery. Rollback
     * must then take the new key out again instead of looking for a previous key that never existed, so the next start comes back
     * to the key-missing state (restore or start over) rather than a database no key can open.
     */
    private const val KEY_FLAG_NEW = "key-new"

    /**
     * How long the replaced files stay on disk after a restore that succeeded (BACKUP_AND_RESTORE_DESIGN section 6:
     * keep previous-* for a grace period, proposed 7 days). Until it runs out the old data can still be put back by
     * hand; the next start or the next restore deletes it once it is older than this.
     */
    const val PREVIOUS_GRACE_MILLIS: Long = 7L * 24 * 60 * 60 * 1000

    /** Writes the grace marker for an undo copy: temp file, flush, rename, so a crash leaves the old marker or the new one, never half of one. */
    private fun writeGrace(dir: File, previous: String, at: Long) {
        val tmp = File(dir, previous + GRACE + ".tmp")
        java.io.FileOutputStream(tmp).use { it.write(at.toString().toByteArray()); it.fd.sync() }
        check(tmp.renameTo(File(dir, previous + GRACE))) { "cannot write grace marker" }
    }

    /** The restore time in the marker, or null if there is none or it cannot be read as a positive number. */
    private fun readGrace(dir: File, previous: String): Long? =
        try { File(dir, previous + GRACE).takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull()?.takeIf { it > 0L } } catch (_: Exception) { null }

    /** Time the undo copy started counting from: the marker, else (copies made before markers existed, or a damaged marker) the newest file time of the set. Null if unknown. */
    private fun graceStart(dir: File, previous: String): Long? =
        readGrace(dir, previous) ?: suffixes.map { File(dir, previous + it) }.filter { it.exists() }.maxOfOrNull { it.lastModified() }?.takeIf { it > 0L }

    /**
     * The ONE state in which a staged key is the only key that opens the book: the active database is present and its key is not. Used by
     * recover()'s clean-up and by the launch record, so the two can never drift apart. A test cannot reach it by accident: it needs a lost key
     * rename or a restore that wrote its staged key and died before its staged database existed.
     */
    fun keptStagedKey(dir: File, active: String, companion: Companion?): Boolean =
        companion != null && File(dir, active).exists() && !companion.active.exists() && companion.staged.exists()

    /** Moves a file; false if it was not moved (the caller decides what that means). */
    private fun move(from: File, to: File): Boolean = from.renameTo(to)

    /** Best effort: ask the OS to write the directory entry to disk. Not every filesystem allows it. */
    private fun syncDir(dir: File) {
        try { java.io.FileInputStream(dir).use { it.fd.sync() } } catch (_: Exception) { }
    }

    /**
     * Syncs the directory that holds the key file. The key lives in a different directory from the database (no-backup storage), so a
     * syncDir(dir) after a key rename covers nothing: the key rename has to be on disk before the marker that says "the swap is done"
     * is deleted, or the next start sees no marker and no key and deletes the staged key in clean-up.
     */
    private fun syncKey(c: Companion?) {
        val parent = c?.active?.parentFile ?: return
        syncDir(parent)
    }

    /** Undo a [swap]: drop the active files and put the previous ones back. Throws if a file could not be put back. */
    fun rollback(dir: File, active: String, previous: String = "previous-$active", companion: Companion? = null, marker: String = BUSINESS_MARKER) {
        suffixes.forEach { File(dir, active + it).delete() }
        val failed = suffixes.filter { s ->
            val p = File(dir, previous + s)
            p.exists() && !move(p, File(dir, active + s))
        }
        if (failed.isEmpty()) File(dir, previous + GRACE).delete() // that undo copy is used up, its marker goes with it
        // the undo copy of an earlier restore, set aside by swap(), becomes the undo copy again (with its marker)
        val olderFailed = (suffixes + GRACE).filter { s ->
            val o = File(dir, "older-$previous" + s)
            o.exists() && !move(o, File(dir, previous + s))
        }
        val keyOk = rollbackKey(companion, markerFlag(dir, marker))
        syncKey(companion) // the key renames above must be on disk before the marker that ends the pending swap is deleted
        val ok = failed.isEmpty() && olderFailed.isEmpty() && keyOk
        // Nothing is pending once the undo is complete, so the marker goes with it. A marker left here would be inherited by the
        // next swap in this process (an existing marker is not rewritten), and a stale "key-new" would then move the working key aside.
        if (ok) File(dir, marker).delete()
        syncDir(dir)
        check(ok) { "rollback could not restore: $failed $olderFailed key=$keyOk" }
    }

    /** The swap marker's value ("", "key" or "key-new"), or null when it cannot be read. Read before the marker is deleted. */
    private fun markerFlag(dir: File, marker: String): String? = try { File(dir, marker).readText().trim() } catch (_: Exception) { null }

    /**
     * Key part of a rollback, decided by what the marker says the interrupted swap was doing.
     *  - "key": a normal restore that moved the key. The active key is deleted only when an undo key exists to take its place.
     *  - "key-new": the lost-key recovery, which had no active key before it ran. The key it put in place is moved back to [Companion.staged]
     *    (never deleted: it is the only copy of that key), so the start comes back to "no key" and the recovery screen offers restore and
     *    start over. Without this the new key would sit on the old database, which it cannot open: a dead end with no way forward.
     *  - "" or null (a swap that never moved the key): only puts the older undo key back.
     */
    private fun rollbackKey(c: Companion?, marker: String?): Boolean {
        if (c == null) return true
        var ok = true
        if (marker == KEY_FLAG_NEW) {
            // The staged key is already where the pre-restore state wants it: nothing to undo, and nothing may be deleted.
            if (c.active.exists() && !c.staged.exists()) ok = move(c.active, c.staged) && ok
        } else if (marker == KEY_FLAG && c.previous.exists()) {
            c.active.delete()
            ok = move(c.previous, c.active)
        }
        if (c.older.exists() && !c.previous.exists()) ok = move(c.older, c.previous) && ok
        return ok
    }

    /**
     * Call once the restored database was opened and checked. Removes the "swap pending" marker so the next start does not
     * treat a finished restore as an interrupted one and roll it back. The previous-* files stay for the grace period.
     */
    fun finish(dir: File, companion: Companion? = null, marker: String = BUSINESS_MARKER, olderPrefix: String = "older-previous-", active: String? = null) {
        File(dir, marker).delete()
        companion?.older?.delete()
        // The new restore is verified, so the undo copy of the restore before it can go; the newest undo copy (previous-*) stays.
        // [olderPrefix] is "older-previous-" plus the database name for a second database, so another database's undo copy is never swept.
        dir.listFiles { f -> f.name.startsWith(olderPrefix) }?.forEach { it.delete() }
        syncDir(dir)
        // CHECKED, not assumed, like complete()'s delete and for a sharper reason: finish() is the ONLY place the marker is cleared on the
        // ordinary restore path (complete() is reached only from recover()). A delete that fails leaves marker + active + previous, and the
        // next start reads that as an interrupted swap, takes the rollback branch, and deletes the book the restore just put in place. So a
        // failed delete drops the undo copy and its key first, which leaves marker + active + NO previous: the finished shape the next start
        // clears without touching the restored book. Then it fails, so this launch reports the restore as unfinished.
        if (File(dir, marker).exists()) {
            // previous-* is "previous-" plus the database name and [olderPrefix] is "older-" plus that same name, so the undo copy can be
            // named even by a caller that did not pass [active]: no caller keeps the rollback shape by forgetting an argument.
            val previous = if (active != null) "previous-$active" else olderPrefix.removePrefix("older-")
            deletePrevious(dir, active ?: "", previous = previous, companion = companion, marker = marker)
            throw SwapIncompleteException("the restore finished but its marker could not be cleared: " + marker, restoreFinished = true)
        }
    }

    /** Drop the replaced files now, without waiting for the grace period. */
    fun deletePrevious(dir: File, active: String, previous: String = "previous-$active", companion: Companion? = null, marker: String = BUSINESS_MARKER) {
        companion?.let { it.previous.delete(); it.older.delete() }
        syncKey(companion) // the undo key is gone on disk before the marker says there is nothing to undo
        (suffixes + GRACE).forEach { File(dir, previous + it).delete(); File(dir, "older-$previous" + it).delete() }
        File(dir, marker).delete()
        syncDir(dir)
    }

    /**
     * Deletes the replaced files only once they are older than [graceMillis], so a restore done by mistake can be
     * undone during the grace period. The whole set (main file, -wal, -shm, -journal) is judged by one time, the grace
     * marker, and goes together: sidecars first, then the main file, then the marker, so an interrupted clean-up is simply
     * finished by the next call. A set whose start time is unknown is kept, and so is one whose start is in the future
     * (the clock went back). Returns true if anything was deleted.
     */
    fun expirePrevious(
        dir: File, active: String, previous: String = "previous-$active",
        now: Long = System.currentTimeMillis(), graceMillis: Long = PREVIOUS_GRACE_MILLIS, companion: Companion? = null,
    ): Boolean {
        val present = suffixes.filter { File(dir, previous + it).exists() }
        if (present.isEmpty() && companion?.previous?.exists() != true) { File(dir, previous + GRACE).delete(); File(dir, previous + GRACE + ".tmp").delete(); return false }
        val start = graceStart(dir, previous) ?: return false
        if (now < start || now - start < graceMillis) return false
        var deleted = false
        (suffixes.drop(1) + suffixes.first()).forEach { s -> // sidecars first, main file last
            val f = File(dir, previous + s)
            if (f.exists()) deleted = f.delete() || deleted
        }
        var keyDeleted = false
        if (companion?.previous?.exists() == true) keyDeleted = companion.previous.delete() // the old key goes with the old data, before the marker
        deleted = keyDeleted || deleted
        File(dir, previous + GRACE).delete()
        if (deleted) syncDir(dir)
        if (keyDeleted) syncKey(companion)
        return deleted
    }

    /**
     * Finishes a swap that was interrupted with the staged copy still the only copy: the restored database (and its staged key, when
     * there is one) is moved into place. This is NOT a rollback: when the active file and the undo copy are both absent, the staged
     * files ARE the data the restore put there, and deleting them (as a plain recovery would) loses it.
     */
    /**
     * Finishes a swap: the key and the sidecars, the main file last, then the marker deleted and the directory synced again.
     * [marker] has NO default: a personal completion that omitted it would delete the business marker.
     */
    fun complete(dir: File, active: String, staged: String, companion: Companion?, marker: String) {
        // The KEY moves first, deliberately. If the database were moved first and the key move then failed, the next start would see the
        // marker with an active file and no undo copy, take the rollback branch, and delete the staged key, which is the only key for the
        // database just put in place: a restored book no key can open. In this order a failure leaves the key where it was, the marker in
        // place, and the next start simply tries again (a key already moved is skipped).
        if (companion != null && companion.staged.exists() && !move(companion.staged, companion.active)) {
            throw SwapIncompleteException("cannot complete the swap: the staged key")
        }
        // The key is in another directory, so syncDir(dir) below does not cover it. Synced HERE, before the database files move and long
        // before the marker goes: otherwise a lost key rename plus a durable marker delete leaves no marker, no active key and a staged key,
        // and the next start's clean-up deletes the only key for the restored book.
        syncKey(companion)
        // Sidecars first, the MAIN file LAST: if a sidecar move failed after the main file was in place, the next start would see the marker
        // with an active file and no undo copy, take the rollback branch, and leave a restored book without its staged -wal. With the main
        // file last, "the active file exists" means the completion finished.
        (suffixes.filter { it.isNotEmpty() } + "").forEach { s ->
            val st = File(dir, staged + s)
            if (st.exists() && !move(st, File(dir, active + s))) throw SwapIncompleteException("cannot complete the swap: $st")
        }
        syncDir(dir)
        // The marker goes HERE, inside the completion, and not in recover() after it: a death between the main file moving and the marker being
        // deleted would leave marker + active + no undo copy, and the next start's rollback branch would delete the active key and put the
        // previous one back, leaving the restored book with a key that cannot open it and no other copy. Synced again, so the deletion is on
        // disk before the caller is told the completion finished.
        // CHECKED, not assumed: a delete() that fails leaves exactly the state this line exists to prevent (marker + active file + no undo
        // copy), so the completion must FAIL here rather than report success. recover() then propagates it, the mode is unopenable for this
        // launch, and the next launch retries the completion, which is idempotent over an already-finished state.
        File(dir, marker).delete()
        if (File(dir, marker).exists()) throw SwapIncompleteException("cannot complete the swap: the marker is still there")
        syncDir(dir)
    }

    /**
     * Startup recovery for an interrupted restore. A marker file is written before the swap and removed only when
     * the swap was checked. If it is still there the restore did not finish, so the previous data is put back
     * (nothing is lost: the old data was kept until then). Also removes an abandoned staging copy and, once the
     * grace period is over, the replaced files of an earlier restore.
     * Returns true when it rolled back.
     */
    fun recover(
        dir: File, active: String, staged: String, previous: String = "previous-$active",
        now: Long = System.currentTimeMillis(), companion: Companion? = null, marker: String = BUSINESS_MARKER,
    ): Boolean {
        var rolledBack = false
        if (File(dir, marker).exists()) {
            val flag = markerFlag(dir, marker)
            val activePresent = File(dir, active).exists()
            val stagedPresent = File(dir, staged).exists()
            if (activePresent && !stagedPresent && !File(dir, previous).exists()) {
                // Previous main ABSENT, active present, staged absent: the swap FINISHED and only its marker was left behind. This is the state a
                // death between swap() returning and finish() leaves (fresh-mode restore, lost-key recovery). A failed marker delete in finish()
                // leaves it too, because finish() drops the undo copy before it reports the failure; with the undo copy still there the same
                // failed delete is NOT this case and must never be read as it. The previous-main branch below is the other case: there the old
                // files were set aside and rolling back is right.
                // The active file is the restored book and its key is the one already in place: rolling back here would delete that key and put
                // the previous one under a book it cannot open, which is the same loss one launch later. Clear the marker and nothing else. If it
                // still cannot be cleared, say so, so the caller treats the completion as unfinished and the next launch tries again.
                // Upgrade case: an install that died mid-swap under the OLD ordering (database files first, key after) and then upgraded
                // presents this shape with its key still under the staged name. Move it in before the marker goes, or the book is left with no
                // key while the key that opens it sits one name away. An active key is never overwritten.
                if (companion != null && !companion.active.exists() && companion.staged.exists()) {
                    if (!move(companion.staged, companion.active)) {
                        throw SwapIncompleteException("the swap finished but its staged key could not be moved in: " + companion.staged)
                    }
                    syncKey(companion) // on disk before the marker goes: a lost move plus a durable marker delete would leave the book with no key
                }
                File(dir, marker).delete()
                if (File(dir, marker).exists()) throw SwapIncompleteException("the swap finished but its marker could not be cleared: " + marker, restoreFinished = true)
            }
            else if (File(dir, previous).exists()) { rollback(dir, active, previous, companion, marker); rolledBack = true }
            else if (!activePresent && stagedPresent) {
                // The swap died before it moved the old files aside (there was nothing to move) and before it moved the staged copy
                // in. The staged copy is the only copy of the restored data, so the swap is FINISHED, never discarded.
                complete(dir, active, staged, companion, marker); rolledBack = true
            }
            else {
                (suffixes + GRACE).forEach { s -> // died right after the old undo copy was set aside: put it back
                    val o = File(dir, "older-$previous" + s); if (o.exists()) move(o, File(dir, previous + s))
                }
                // Only when there really is a staged copy to roll back to: with nothing staged and nothing active there is no book to put the
                // previous key back under, so the key stays where it is.
                if (companion != null && stagedPresent) {
                    rollbackKey(companion, flag)
                    syncKey(companion) // the key is back on disk before the marker that says nothing is pending is deleted
                    rolledBack = rolledBack || flag == KEY_FLAG || flag == KEY_FLAG_NEW
                }
            }
            // Checked: an all-absent state with a marker that cannot be cleared would otherwise repeat silently at every launch.
            if (File(dir, marker).exists()) {
                File(dir, marker).delete()
                if (File(dir, marker).exists()) throw SwapIncompleteException("the swap left nothing to finish and its marker could not be cleared: " + marker)
            }
        } else if (!File(dir, active).exists() && File(dir, previous).exists()) {
            rollback(dir, active, previous, marker = marker); rolledBack = true
        }
        suffixes.forEach { File(dir, staged + it).delete() }
        // The staged key is KEPT in exactly one state: the active database is present and its key is not, so the staged key is the only key that
        // opens the restored book. Everywhere else it is an abandoned staging copy and goes with the staged database (an abandoned staged
        // restore has no active database either, and its key is orphaned, not precious).
        if (companion != null && !keptStagedKey(dir, active, companion)) companion.staged.delete()
        expirePrevious(dir, active, previous, now, companion = companion)
        return rolledBack
    }

    fun swap(dir: File, active: String, staged: String, previous: String = "previous-$active", companion: Companion? = null, marker: String = BUSINESS_MARKER, keyStagedHere: Boolean) {
        check(File(dir, staged).exists()) { "staged database missing" }
        // INTENT, not existence: only a restore that staged its own key (the recovery path) may move one. A leftover staged key from an earlier
        // restore would otherwise be moved over this mode's active key, and the real key would go to previous-key until expirePrevious deleted it.
        // A leftover is harmless now: swap never moves it, and recover()'s clean-up drops it once the active key is in place.
        val withKey = companion != null && keyStagedHere && companion.staged.exists()
        val older = "older-$previous"
        (suffixes + GRACE).forEach { File(dir, older + it).delete() }
        // Written empty rather than merely created: a marker left by a swap that never finished must not be inherited by this one,
        // or its "key-new" would apply to a rollback that never touched the key.
        try { java.io.FileOutputStream(File(dir, marker)).use { it.fd.sync() } } catch (e: Exception) { throw IllegalStateException("cannot write swap marker", e) }
        syncDir(dir)
        val moved = mutableListOf<Pair<File, File>>()
        val restoredAt = System.currentTimeMillis()
        try {
            // An undo copy from an earlier restore is NOT deleted yet: it moves aside and is dropped only by finish(), after this restore opened and checked.
            (suffixes + GRACE).forEach { s ->
                val p = File(dir, previous + s)
                if (p.exists()) { val o = File(dir, older + s); check(move(p, o)) { "cannot move $p" }; moved += o to p }
            }
            if (companion != null && companion.previous.exists()) { // the undo key of an earlier restore moves aside with its database files
                check(move(companion.previous, companion.older)) { "cannot move ${companion.previous}" }; moved += companion.older to companion.previous
            }
            // The marker says "key" only now, after any earlier undo key is aside: from here on previous-key can only be the one this swap makes.
            // "key" when the database had a key to put aside, "key-new" when it had none (lost-key recovery): the rollback differs.
            if (withKey) java.io.FileOutputStream(File(dir, marker)).use { it.write((if (companion!!.active.exists()) KEY_FLAG else KEY_FLAG_NEW).toByteArray()); it.fd.sync() }
            suffixes.forEach { s ->
                val a = File(dir, active + s)
                if (a.exists()) {
                    val p = File(dir, previous + s); check(move(a, p)) { "cannot move $a" }; moved += p to a
                    // renameTo keeps the old file's time (maybe months back); the grace period must count from the restore.
                    p.setLastModified(restoredAt)
                }
            }
            // One restore time for the whole undo copy, written once the old files are all aside (grace counts from the restore).
            if (suffixes.any { File(dir, previous + it).exists() }) writeGrace(dir, previous, restoredAt)
            // The KEY moves first, as in complete(): with the database files first, a death between that loop and the key move leaves active
            // present, staged absent, previous absent - the finished shape with the key not yet in place - so the finished branch would clear the
            // marker and cleanup would delete the staged key, leaving the restored book under the old key or with none. Key first makes "the
            // active main file is present" imply its key is already in place.
            if (withKey) {
                if (companion!!.active.exists()) { check(move(companion.active, companion.previous)) { "cannot move key" }; moved += companion.previous to companion.active }
                check(move(companion.staged, companion.active)) { "cannot move staged key" }; moved += companion.active to companion.staged
                syncKey(companion) // the key dir is not the database dir: this rename is not covered by syncDir(dir) at the end of the try
            }
            // Sidecars first, the MAIN file last, exactly as complete() does: "the active file exists and the staged one does not" must mean the
            // restore is in, so a death in this loop can never leave a finished-looking main file without its -wal.
            (suffixes.filter { it.isNotEmpty() } + "").forEach { s ->
                val st = File(dir, staged + s)
                if (st.exists()) { val a = File(dir, active + s); check(move(st, a)) { "cannot move $st" }; moved += a to st }
            }
            syncDir(dir)
        } catch (e: Throwable) {
            // Put every moved file back, newest first, and say so loudly if one cannot be put back.
            val stuck = moved.asReversed().filter { (from, to) -> from.exists() && !move(from, to) }
            syncKey(companion) // an undone key rename has to be on disk before the marker that ends the pending swap is deleted
            if (stuck.isEmpty()) File(dir, marker).delete()
            throw if (stuck.isEmpty()) e else IllegalStateException("swap failed and ${stuck.size} files could not be put back; recovery runs at next start", e)
        }
    }

    /**
     * "Start over" when the key is lost: moves the database files and the key file aside as unreadable-<time>-*, so the app starts
     * with a new key and an empty book. The moved files themselves are never deleted, and no clean-up here or in [expirePrevious] ever
     * matches those names. The one thing this DOES delete is this slot's own undo copy (previous-<db> and older-previous-<db>): start over
     * must take effect, and an undo copy left behind would be rolled back over the new empty book at the next start.
     * If a move fails, the files already moved are put back and the error is thrown. Returns the prefix used.
     */
    fun setAside(dir: File, active: String, key: File?, now: Long = System.currentTimeMillis()): String {
        val prefix = "unreadable-$now-"
        val moved = mutableListOf<Pair<File, File>>()
        try {
            suffixes.forEach { s ->
                val a = File(dir, active + s)
                if (a.exists()) { val to = File(dir, prefix + active + s); check(move(a, to)) { "cannot move $a" }; moved += to to a }
            }
            if (key != null && key.exists()) { val to = File(key.parentFile, prefix + key.name); check(move(key, to)) { "cannot move $key" }; moved += to to key; syncDir(key.parentFile) } // "start over" must be on disk before the new key is written
            // "Start over" must actually take effect: this slot's undo copy is dropped, or a later start would treat it as an
            // interrupted restore and put the old book back inside its grace window.
            (suffixes + GRACE).forEach { s -> File(dir, "previous-$active" + s).delete(); File(dir, "older-previous-$active" + s).delete() }
        } catch (e: Throwable) {
            moved.asReversed().forEach { (from, to) -> if (from.exists()) move(from, to) }
            throw e
        }
        syncDir(dir)
        return prefix
    }
}
