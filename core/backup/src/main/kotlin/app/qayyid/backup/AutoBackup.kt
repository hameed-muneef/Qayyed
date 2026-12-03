package app.qayyid.backup

/**
 * Naming and rotation for the scheduled automatic backup. Pure Kotlin with no Android types, so the rules are
 * JVM-testable; the app side (a SAF folder or the app-private directory) only supplies file names and timestamps.
 */
object AutoBackup {
    const val PREFIX = "qayyid-auto-"
    const val EXT = ".qyb"

    /** How many automatic backups a destination keeps. Older ones are deleted; the newest [KEEP] stay. */
    const val KEEP = 7

    /** The file name one run writes, e.g. qayyid-auto-2026-12-03.qyb. */
    fun fileName(isoDate: String): String = "$PREFIX$isoDate$EXT"

    /**
     * True only for a file one of our runs could have written: our prefix, our extension, and a date in the middle
     * (a duplicate suffix like " (1)", which the storage framework may add, still counts). Anything else in the
     * destination is never ours and is never touched.
     */
    fun isOurs(name: String): Boolean {
        if (!name.startsWith(PREFIX) || !name.endsWith(EXT)) return false
        val middle = name.removePrefix(PREFIX).removeSuffix(EXT).substringBefore(' ')
        return middle.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))
    }

    /** One file in the destination: an opaque [id] for the delete call, its display [name], and last-modified millis. */
    class Entry<T>(val id: T, val name: String, val lastModified: Long)

    /** The ids to delete so the newest [keep] of OUR files stay. Files that are not ours are never returned. */
    fun <T> toDelete(files: List<Entry<T>>, keep: Int = KEEP): List<T> =
        files.filter { isOurs(it.name) }.sortedByDescending { it.lastModified }.drop(keep).map { it.id }
}
