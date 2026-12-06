package app.qayyid.backup

/**
 * Naming and rotation for the scheduled automatic backup. Pure Kotlin with no Android types, so the rules are
 * JVM-testable; the app side (a SAF folder or the app-private directory) only supplies file names and timestamps.
 */
object AutoBackup {
    const val PREFIX = "qayyid-auto-"
    const val EXT = ".qyb"

    /** The extension a run writes under while its bytes are still being written and read back. Never a backup. */
    const val PART_EXT = ".part"

    /** How many automatic backups a destination keeps. Older ones are deleted; the newest [KEEP] stay. */
    const val KEEP = 7

    /** The file name one run writes, e.g. qayyid-auto-2026-12-03.qyb. Only a file that read back clean gets it. */
    fun fileName(isoDate: String, mode: BackupMode): String = "$PREFIX$isoDate${tagOf(mode)}$EXT"

    /** What follows the date in a file name: nothing for business (every name an install already has stays valid), "-personal" for personal. After the date, never before the prefix, so [isOurs] and the listing rules keep working. */
    private fun tagOf(mode: BackupMode): String = if (mode == BackupMode.PERSONAL) "-personal" else ""

    /**
     * The name a run writes under FIRST, e.g. qayyid-auto-2026-12-03.part. The bytes are written and read back under
     * this name, and only then is the file renamed to [fileName]. So a run the system kills mid-write leaves a file
     * [isOurs] refuses: it is never counted as one of our backups and never takes part in rotation.
     */
    fun partName(isoDate: String, mode: BackupMode): String = "$PREFIX$isoDate${tagOf(mode)}$PART_EXT"

    /** The temporary name that belongs to one final name, so the writer and the renamer cannot disagree about it. */
    fun partOf(finalName: String): String = finalName.removeSuffix(EXT) + PART_EXT

    /**
     * True only for a file one of our runs could have written: our prefix, our extension, and a date in the middle
     * (a duplicate suffix like " (1)", which the storage framework may add, still counts). Anything else in the
     * destination is never ours and is never touched.
     */
    fun isOurs(name: String): Boolean {
        if (!name.startsWith(PREFIX) || !name.endsWith(EXT)) return false
        return modeOf(name) != null
    }

    /** The mode a file of ours was written for (the part after the date), or null when the name is not one of ours. */
    fun modeOf(name: String): BackupMode? {
        if (!name.startsWith(PREFIX) || !name.endsWith(EXT)) return null
        val middle = name.removePrefix(PREFIX).removeSuffix(EXT).substringBefore(' ')
        return when {
            middle.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) -> BackupMode.BUSINESS
            middle.matches(Regex("\\d{4}-\\d{2}-\\d{2}-personal")) -> BackupMode.PERSONAL
            else -> null
        }
    }

    /** One file in the destination: an opaque [id] for the delete call, its display [name], and last-modified millis. */
    class Entry<T>(val id: T, val name: String, val lastModified: Long)

    /**
     * Our files, newest first, ordered by the date in the NAME. The provider's last-modified is only a tie-break (a same-day
     * duplicate): a provider that returns nothing for it (every file reads as 0) or a phone clock set backwards must not
     * change which file is the newest. A file that is not ours is never in the list.
     */
    fun <T> newestFirst(files: List<Entry<T>>, mode: BackupMode): List<Entry<T>> =
        files.filter { modeOf(it.name) == mode }
            .sortedWith(compareByDescending<Entry<T>> { dateOf(it.name) }.thenByDescending { it.lastModified }.thenByDescending { it.name })

    /** The yyyy-mm-dd inside one of our file names. Only call it for a name [isOurs] accepted. */
    private fun dateOf(name: String): String = name.removePrefix(PREFIX).removeSuffix(EXT).substringBefore(' ').take(10)

    /**
     * The ids to delete so the newest [keep] of OUR files stay. Files that are not ours are never returned, and neither is
     * the file named [justWritten]: the run that just wrote and verified it must never delete it, whatever the order says.
     */
    fun <T> toDelete(files: List<Entry<T>>, mode: BackupMode, keep: Int = KEEP, justWritten: String? = null): List<T> =
        newestFirst(files, mode).drop(keep).filter { it.name != justWritten }.map { it.id }

    /**
     * How many nights in a row may be missed before the screen says the backups stopped. One is a phone that was off
     * or an alarm the system deferred; two missed nights in a row means the chain itself is not running.
     */
    const val STALE_AFTER_DAYS = 2L

    /**
     * Whole days since the last successful run, or -1 when there has never been one. The settings screen says the
     * backups stopped only when this passes [STALE_AFTER_DAYS]: before that, one missed night is normal, and a shop
     * that never turned the feature on must not be told its backups stopped.
     */
    fun overdueDays(lastOkAt: Long, now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Long {
        if (lastOkAt <= 0L) return -1L
        val last = java.time.Instant.ofEpochMilli(lastOkAt).atZone(zone).toLocalDate()
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return java.time.temporal.ChronoUnit.DAYS.between(last, today).coerceAtLeast(0L)
    }

    /** True only when a run has succeeded before and the last one is older than [STALE_AFTER_DAYS]. */
    fun backupsStopped(lastOkAt: Long, now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Boolean =
        overdueDays(lastOkAt, now, zone) > STALE_AFTER_DAYS

    /** Which destination one run used. */
    enum class Destination { TREE, APP, NONE }

    /** The recorded outcome of one run: its destination and the new shared-failure marker. */
    class Outcome(val destination: Destination, val sharedFailedAt: Long)

    /**
     * The outcome rule. The shared-failure marker is STICKY (peer condition on the app-storage fallback: the
     * merchant must see that the shared copy did not happen, so he can fix the folder permission): it is set when
     * a folder is picked but the shared copy did not happen, keeps the FIRST failure's time while the failure
     * stands, and only a successful shared-folder write clears it. An app-storage copy is a fallback, never a
     * clear. No picked folder = no marker: app storage is the sanctioned destination then, not a failure.
     */
    fun afterRun(treeConfigured: Boolean, treeWrote: Boolean, appWrote: Boolean, sharedFailedAt: Long, now: Long): Outcome {
        val marker = if (treeConfigured && !treeWrote && sharedFailedAt == 0L) now else if (treeWrote) 0L else sharedFailedAt
        val dest = if (treeWrote) Destination.TREE else if (appWrote) Destination.APP else Destination.NONE
        return Outcome(dest, marker)
    }

    /** What the picked folder plus a typed recovery key told the enable flow. */
    enum class KeyCheck {
        /** The folder holds none of our automatic backups: a fresh key can be generated. */
        NO_FILES,
        /** The typed key opened at least one of our files: enabling keeps using THAT key. */
        VERIFIED,
        /** A readable file said the key is wrong: refuse visibly, enable nothing, generate nothing. */
        MISMATCH,
        /**
         * Files exist but EVERY tried one was corrupt or unreadable, so no file could judge the key at all. Not a
         * wrong key: the screen says the files are unreadable, not that the key failed (peer's edge; our call to
         * distinguish, flagged for the owner).
         */
        UNREADABLE,
    }

    /**
     * The enable-flow verdict from per-file attempts (peer's data-loss closing: after a reinstall, re-enabling must
     * not strand files written under an older key). [wrongKey] counts the files that were READABLE and refused the
     * key; a corrupt or unreadable file counts nowhere - it is skipped, and only when every tried file is one does
     * the verdict become UNREADABLE. Pure so it is JVM-tested; the app side only classifies and counts.
     */
    /** What the enable flow does next, so the screen only shows words and calls one of these. */
    enum class EnableAction {
        /** No backups of ours in the folder: generate a fresh key and show it. */
        FRESH,
        /** The folder has our backups and the typed key opened one: enable with THAT key, generate nothing. */
        WITH_KEY,
        /** The folder has our backups and no key has been typed yet: ask for the key the merchant wrote down. */
        ASK_FOR_KEY,
        /** A readable backup refused the key: refuse, change nothing. */
        REFUSE,
        /** Files exist but none could be read, so the key was never judged: say the files are unreadable, change nothing. */
        UNREADABLE,
    }

    /**
     * The enable-flow decision, pure: [hasOurBackups] from the folder listing, [typedKeyProvided] whether the merchant
     * has typed anything yet, and [check] the verdict once a key was typed. Kept here so the screen has no branch of
     * its own to get wrong, and so the unsafe path (a new key over a folder of old-key files) is unreachable by
     * construction: WITH_KEY is the only action that enables while files exist, and it needs a verified key.
     */
    fun enableAction(hasOurBackups: Boolean, typedKeyProvided: Boolean, check: KeyCheck?): EnableAction = when {
        !hasOurBackups -> EnableAction.FRESH
        !typedKeyProvided || check == null || check == KeyCheck.NO_FILES -> EnableAction.ASK_FOR_KEY
        check == KeyCheck.VERIFIED -> EnableAction.WITH_KEY
        check == KeyCheck.MISMATCH -> EnableAction.REFUSE
        else -> EnableAction.UNREADABLE
    }

    fun keyCheck(tried: Int, opened: Int, wrongKey: Int): KeyCheck = when {
        tried == 0 -> KeyCheck.NO_FILES
        opened > 0 -> KeyCheck.VERIFIED
        wrongKey > 0 -> KeyCheck.MISMATCH
        else -> KeyCheck.UNREADABLE
    }
}
