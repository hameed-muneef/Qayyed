package app.qayyid.database

import java.io.File

/**
 * Replaces the active database files with a verified staged copy. The old files are kept as previous-*
 * until the caller deletes them, and are put back if any step fails. Close both databases first.
 */
object DatabaseSwap {
    private val suffixes = listOf("", "-wal", "-shm", "-journal")

    fun swap(dir: File, active: String, staged: String, previous: String = "previous-$active") {
        suffixes.forEach { File(dir, previous + it).delete() }
        val moved = mutableListOf<Pair<File, File>>()
        try {
            suffixes.forEach { s ->
                val a = File(dir, active + s)
                if (a.exists()) { val p = File(dir, previous + s); check(a.renameTo(p)) { "cannot move $a" }; moved += p to a }
            }
            check(File(dir, staged).exists()) { "staged database missing" }
            suffixes.forEach { s ->
                val st = File(dir, staged + s)
                if (st.exists()) { val a = File(dir, active + s); check(st.renameTo(a)) { "cannot move $st" }; moved += a to st }
            }
        } catch (e: Throwable) {
            moved.asReversed().forEach { (from, to) -> if (from.exists()) from.renameTo(to) }
            throw e
        }
    }
}
