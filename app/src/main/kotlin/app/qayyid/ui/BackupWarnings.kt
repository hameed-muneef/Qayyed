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
