package app.qayyid.ui

import app.qayyid.S
import app.qayyid.backup.AutoBackup
import app.qayyid.data.Prefs
import app.qayyid.data.ScheduledBackup

/**
 * What Home says about the merchant's backups: that the last scheduled copy failed, and that the chain has stopped.
 *
 * Both lines already exist under Settings > automatic backup, and a merchant who never opens that section learned nothing. The
 * same two sentences are shown on Home, decided here so the rule lives in one place and can be read without a screen: the
 * failure line only when the last run actually failed, the stale line only when the chain is past its threshold (the rule is
 * [AutoBackup.backupsStopped], which already refuses to speak about a feature that never ran). Nothing is said while the feature
 * is off, and nothing is said when there is nothing wrong.
 */
fun backupWarningLines(prefs: Prefs?, now: Long = System.currentTimeMillis()): List<String> =
    if (prefs == null) emptyList()
    else backupWarningLines(prefs.autoBackupOn, prefs.autoBackupLastStatus, prefs.autoBackupLastAt, now)

/** The same rule over plain values, so it can be read without a settings file: off says nothing, and nothing wrong says nothing. */
fun backupWarningLines(on: Boolean, lastStatus: String?, lastOkAt: Long, now: Long): List<String> {
    if (!on) return emptyList()
    val lines = ArrayList<String>(2)
    if (lastStatus == ScheduledBackup.STATUS_FAILED) lines += S.backupFailed
    if (AutoBackup.backupsStopped(lastOkAt, now)) lines += S.autoBackupStale(AutoBackup.overdueDays(lastOkAt, now))
    return lines
}

/**
 * The one line Home says when a file this book owns could not be read at launch, or null.
 *
 * Read from the tagged startup failure rather than the ring's newest line: the ring also holds restores, exports, reminders and
 * scheduled backups, and saying "your budgets could not be read" because an export failed is the same class of mistake as a
 * sentence that named a door it had locked (audit, 20 Dec 2026). It names the restore route because that is the way back.
 */
/**
 * The one line Home says when the app refused a write, or null.
 *
 * [Prefs.writeFailures] is written from every refusal path and was read by nothing: the merchant saw the refusal at the moment it
 * happened and never again, so a book that had stopped saving looked exactly like one that had not (main's instruction, 22 Dec
 * 2026). It is not the read notice: a refused write and an unreadable file are different faults, they send him to different
 * places, and one sentence for both would be the class of mistake the read tag exists to avoid. The line is cleared when a write
 * lands again ([Prefs.clearWriteFailures]), because a notice about a write that now works is a lie about the present.
 */
fun writeFailureWarning(prefs: Prefs?): String? = writeFailureWarning(prefs?.writeFailures ?: emptyList())

/** The same rule over the ring's lines, so it can be read without a settings file. Newest first, as [Prefs.writeFailures] keeps them. */
fun writeFailureWarning(lines: List<String>): String? {
    val newest = lines.firstOrNull { it.isNotBlank() } ?: return null
    // The ring's line is "kind time exception code": the kind is the first word, and the sentence does not repeat the internals.
    val kind = newest.substringBefore(' ').ifBlank { "write" }
    return S.homeWriteRefused(kind)
}

fun startupReadWarning(prefs: Prefs?): String? {
    val line = prefs?.startupReadFailure ?: return null
    return if (line.contains(" budgets")) S.homeStartupReadBudgets else null
}
