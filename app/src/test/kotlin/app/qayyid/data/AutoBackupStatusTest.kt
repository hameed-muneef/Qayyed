package app.qayyid.data

import app.qayyid.backup.AutoBackup
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What a nightly run leaves for the settings screen to read.
 *
 * The strings are asserted as literals, not as constants: the status is written into prefs and read back by a different
 * screen, so a rename in one place would silently stop the marker appearing. The case that matters most is the fallback:
 * the merchant picked a shared folder, it could not be written, and the only copy of his book is now inside the app. The
 * screen has to say so, which means the status has to be exactly ok_app.
 */
class AutoBackupStatusTest {

    @Test fun aSharedFolderWriteIsOkTree() {
        val out = AutoBackup.afterRun(treeConfigured = true, treeWrote = true, appWrote = false, sharedFailedAt = 0L, now = 1_000L)
        assertEquals("ok_tree", ScheduledBackup.statusOf(out.destination))
    }

    @Test fun aFallbackToAppStorageIsOkApp() {
        val out = AutoBackup.afterRun(treeConfigured = true, treeWrote = false, appWrote = true, sharedFailedAt = 0L, now = 1_000L)
        assertEquals("ok_app", ScheduledBackup.statusOf(out.destination))
        assertEquals(1_000L, out.sharedFailedAt) // the first failure's time, kept for the marker line
    }

    @Test fun aFallbackKeepsTheFailureMarkerItAlreadyHad() {
        val out = AutoBackup.afterRun(treeConfigured = true, treeWrote = false, appWrote = true, sharedFailedAt = 5_000L, now = 9_000L)
        assertEquals("ok_app", ScheduledBackup.statusOf(out.destination))
        assertEquals(5_000L, out.sharedFailedAt) // a fallback copy never clears the marker
    }

    @Test fun aRunThatWroteNothingIsFailed() {
        val out = AutoBackup.afterRun(treeConfigured = true, treeWrote = false, appWrote = false, sharedFailedAt = 0L, now = 1_000L)
        assertEquals("failed", ScheduledBackup.statusOf(out.destination))
    }
}
