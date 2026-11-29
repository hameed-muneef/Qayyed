package app.qayyid.database

import java.io.File

/**
 * Replaces the active database files with a verified staged copy. The old files are kept as previous-*
 * for a grace period so a mistaken restore can be undone, and are put back if any step fails. Close both
 * databases first.
 */
object DatabaseSwap {
    private val suffixes = listOf("", "-wal", "-shm", "-journal")
    private const val MARKER = "swap.pending"

    /**
     * How long the replaced files stay on disk after a restore that succeeded (BACKUP_AND_RESTORE_DESIGN section 6:
     * keep previous-* for a grace period, proposed 7 days). Until it runs out the old data can still be put back by
     * hand; the next start or the next restore deletes it once it is older than this.
     */
    const val PREVIOUS_GRACE_MILLIS: Long = 7L * 24 * 60 * 60 * 1000

    /** Moves a file; false if it was not moved (the caller decides what that means). */
    private fun move(from: File, to: File): Boolean = from.renameTo(to)

    /** Best effort: ask the OS to write the directory entry to disk. Not every filesystem allows it. */
    private fun syncDir(dir: File) {
        try { java.io.FileInputStream(dir).use { it.fd.sync() } } catch (_: Exception) { }
    }

    /** Undo a [swap]: drop the active files and put the previous ones back. Throws if a file could not be put back. */
    fun rollback(dir: File, active: String, previous: String = "previous-$active") {
        suffixes.forEach { File(dir, active + it).delete() }
        val failed = suffixes.filter { s ->
            val p = File(dir, previous + s)
            p.exists() && !move(p, File(dir, active + s))
        }
        // the undo copy of an earlier restore, set aside by swap(), becomes the undo copy again
        val olderFailed = suffixes.filter { s ->
            val o = File(dir, "older-$previous" + s)
            o.exists() && !move(o, File(dir, previous + s))
        }
        syncDir(dir)
        check(failed.isEmpty() && olderFailed.isEmpty()) { "rollback could not restore: $failed $olderFailed" }
    }

    /**
     * Call once the restored database was opened and checked. Removes the "swap pending" marker so the next start does not
     * treat a finished restore as an interrupted one and roll it back. The previous-* files stay for the grace period.
     */
    fun finish(dir: File) {
        File(dir, MARKER).delete()
        // The new restore is verified, so the undo copy of the restore before it can go; the newest undo copy (previous-*) stays.
        dir.listFiles { f -> f.name.startsWith("older-previous-") }?.forEach { it.delete() }
        syncDir(dir)
    }

    /** Drop the replaced files now, without waiting for the grace period. */
    fun deletePrevious(dir: File, active: String, previous: String = "previous-$active") {
        suffixes.forEach { File(dir, previous + it).delete(); File(dir, "older-$previous" + it).delete() }
        File(dir, MARKER).delete()
        syncDir(dir)
    }

    /**
     * Deletes the replaced files only once they are older than [graceMillis], so a restore done by mistake can be
     * undone during the grace period. A file whose timestamp is unknown is kept. Returns true if anything was deleted.
     */
    fun expirePrevious(
        dir: File, active: String, previous: String = "previous-$active",
        now: Long = System.currentTimeMillis(), graceMillis: Long = PREVIOUS_GRACE_MILLIS,
    ): Boolean {
        var deleted = false
        suffixes.forEach { s ->
            val p = File(dir, previous + s)
            val at = p.lastModified()
            if (p.exists() && at > 0L && now - at >= graceMillis) deleted = p.delete() || deleted
        }
        if (deleted) syncDir(dir)
        return deleted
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
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        var rolledBack = false
        if (File(dir, MARKER).exists()) {
            if (File(dir, previous).exists()) { rollback(dir, active, previous); rolledBack = true }
            else suffixes.forEach { s -> // died right after the old undo copy was set aside: put it back
                val o = File(dir, "older-$previous" + s); if (o.exists()) move(o, File(dir, previous + s))
            }
            File(dir, MARKER).delete()
        } else if (!File(dir, active).exists() && File(dir, previous).exists()) {
            rollback(dir, active, previous); rolledBack = true
        }
        suffixes.forEach { File(dir, staged + it).delete() }
        expirePrevious(dir, active, previous, now)
        return rolledBack
    }

    fun swap(dir: File, active: String, staged: String, previous: String = "previous-$active") {
        check(File(dir, staged).exists()) { "staged database missing" }
        val older = "older-$previous"
        suffixes.forEach { File(dir, older + it).delete() }
        check(File(dir, MARKER).createNewFile() || File(dir, MARKER).exists()) { "cannot write swap marker" }
        syncDir(dir)
        val moved = mutableListOf<Pair<File, File>>()
        try {
            // An undo copy from an earlier restore is NOT deleted yet: it moves aside and is dropped only by finish(), after this restore opened and checked.
            suffixes.forEach { s ->
                val p = File(dir, previous + s)
                if (p.exists()) { val o = File(dir, older + s); check(move(p, o)) { "cannot move $p" }; moved += o to p }
            }
            suffixes.forEach { s ->
                val a = File(dir, active + s)
                if (a.exists()) {
                    val p = File(dir, previous + s); check(move(a, p)) { "cannot move $a" }; moved += p to a
                    // renameTo keeps the old file's time (maybe months back); the grace period must count from the restore.
                    p.setLastModified(System.currentTimeMillis())
                }
            }
            suffixes.forEach { s ->
                val st = File(dir, staged + s)
                if (st.exists()) { val a = File(dir, active + s); check(move(st, a)) { "cannot move $st" }; moved += a to st }
            }
            syncDir(dir)
        } catch (e: Throwable) {
            // Put every moved file back, newest first, and say so loudly if one cannot be put back.
            val stuck = moved.asReversed().filter { (from, to) -> from.exists() && !move(from, to) }
            if (stuck.isEmpty()) File(dir, MARKER).delete()
            throw if (stuck.isEmpty()) e else IllegalStateException("swap failed and ${stuck.size} files could not be put back; recovery runs at next start", e)
        }
    }
}
