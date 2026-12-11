package app.qayyid.domain

/**
 * How long a box file that was created for a share stays on the phone.
 *
 * The merchant's common failure is not a full disk, it is a share sheet he cancelled: the file was written, WhatsApp never
 * took it, and that file is the only copy of the day's export. Deleting the previous file the moment the next export opens
 * (what the cache folder used to do) takes that copy away and leaves the share URI pointing at nothing, so a cancelled
 * handoff could not be re-shared and the merchant had to build the day again. Files are kept for [KEEP_DAYS] instead, and
 * the folder is capped at [MAX_FILES] so the cache still cannot grow without end.
 *
 * Pure: it decides from names and timestamps, and the caller does the deleting.
 */
object BoxFileKeep {
    /** Long enough to cover a handoff the merchant only notices a day or two later, short enough to keep the cache small. */
    const val KEEP_DAYS = 7
    /** A merchant sends a day at a time; twelve is over a week of them, and the cap also bounds a burst of re-sends. */
    const val MAX_FILES = 12
    private const val DAY_MILLIS = 24L * 60 * 60 * 1000

    /**
     * The names to delete before a new file is written: every file older than [KEEP_DAYS], then, when more than [MAX_FILES]
     * are still young, the oldest of those. A timestamp in the future counts as young, so a clock that jumped backwards
     * cannot delete the file it just wrote.
     */
    fun stale(files: List<Pair<String, Long>>, now: Long): List<String> {
        val limit = KEEP_DAYS.toLong() * DAY_MILLIS
        val (old, young) = files.partition { now - it.second > limit }
        val overCap = if (young.size > MAX_FILES) young.sortedBy { it.second }.take(young.size - MAX_FILES) else emptyList()
        return old.map { it.first } + overCap.map { it.first }
    }
}
