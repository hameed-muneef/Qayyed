package app.qayyid.backup

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The enable flow's decision, so the unsafe combination cannot be reached from a screen: a folder that already holds
 * our backups never leads to a fresh key. Only a verified key enables, and a wrong or unreadable folder changes
 * nothing.
 */
class EnableActionTest {
    private fun act(hasFiles: Boolean, typed: Boolean, check: AutoBackup.KeyCheck?) =
        AutoBackup.enableAction(hasFiles, typed, check)

    @Test fun anEmptyFolderGetsAFreshKey() {
        assertEquals(AutoBackup.EnableAction.FRESH, act(hasFiles = false, typed = false, check = null))
        assertEquals(AutoBackup.EnableAction.FRESH, act(hasFiles = false, typed = true, check = AutoBackup.KeyCheck.NO_FILES))
    }

    @Test fun aFolderWithOurBackupsNeverGetsAFreshKey() {
        // The data-loss trap: files exist, so there is no path from here to a new key.
        assertEquals(AutoBackup.EnableAction.ASK_FOR_KEY, act(hasFiles = true, typed = false, check = null))
        assertEquals(AutoBackup.EnableAction.ASK_FOR_KEY, act(hasFiles = true, typed = true, check = null))
    }

    @Test fun aVerifiedKeyEnablesWithThatKey() {
        assertEquals(AutoBackup.EnableAction.WITH_KEY, act(hasFiles = true, typed = true, check = AutoBackup.KeyCheck.VERIFIED))
    }

    @Test fun aWrongKeyRefusesAndChangesNothing() {
        assertEquals(AutoBackup.EnableAction.REFUSE, act(hasFiles = true, typed = true, check = AutoBackup.KeyCheck.MISMATCH))
    }

    @Test fun anUnreadableFolderIsNotAWrongKey() {
        assertEquals(AutoBackup.EnableAction.UNREADABLE, act(hasFiles = true, typed = true, check = AutoBackup.KeyCheck.UNREADABLE))
    }

    @Test fun theEscapeHatchIsTheOnlyWayToANewKeyOverOldFiles() {
        // enableScheduledBackup() (the plain new-key path) is not reachable from this decision at all: the only
        // actions it can return while files exist are ASK_FOR_KEY, WITH_KEY, REFUSE and UNREADABLE.
        val outcomes = listOf(false, true).flatMap { typed ->
            listOf(null, AutoBackup.KeyCheck.NO_FILES, AutoBackup.KeyCheck.VERIFIED, AutoBackup.KeyCheck.MISMATCH, AutoBackup.KeyCheck.UNREADABLE)
                .map { act(hasFiles = true, typed = typed, check = it) }
        }
        assertEquals(setOf(AutoBackup.EnableAction.ASK_FOR_KEY, AutoBackup.EnableAction.WITH_KEY, AutoBackup.EnableAction.REFUSE, AutoBackup.EnableAction.UNREADABLE), outcomes.toSet())
    }
}
