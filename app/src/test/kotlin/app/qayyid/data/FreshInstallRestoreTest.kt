package app.qayyid.data

import app.qayyid.backup.BackupMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fresh-install restore decisions, and the personal backup prompt's rule. Both are pure, so they are tested here without a phone. */
class FreshInstallRestoreTest {

    @Test fun onlyAPersonalFileOnAnInstallWithNoModeNeedsAModeMade() {
        assertTrue(FreshInstallRestore.needsCreate(BackupMode.PERSONAL, hasAnyMode = false))
        assertFalse("a business file restores into business as always", FreshInstallRestore.needsCreate(BackupMode.BUSINESS, hasAnyMode = false))
        assertFalse("an install that already has a mode is never given one unasked", FreshInstallRestore.needsCreate(BackupMode.PERSONAL, hasAnyMode = true))
    }

    @Test fun theTargetIsPersonalOnlyForThatCaseAndOtherwiseTheActiveMode() {
        assertEquals(Mode.PERSONAL, FreshInstallRestore.target(BackupMode.PERSONAL, hasAnyMode = false, active = Mode.BUSINESS))
        assertEquals("a personal file on an existing install stays in the active mode and is refused there", Mode.BUSINESS,
            FreshInstallRestore.target(BackupMode.PERSONAL, hasAnyMode = true, active = Mode.BUSINESS))
        assertEquals(Mode.BUSINESS, FreshInstallRestore.target(BackupMode.BUSINESS, hasAnyMode = false, active = Mode.BUSINESS))
    }

    /**
     * Every book gets the prompt once, not the personal one only: a book that has just been made has no backup, and the key that opens it
     * lives in this phone's keystore rather than being derived from the PIN, so losing the phone without a backup loses the book. The
     * wording follows the book (the personal book's approved text, the app's general backup text for any other), so one condition serves
     * both. Dismissing it is still for good, per mode.
     */
    @Test fun thePromptIsForEveryBookAndOnlyUntilItIsDismissed() {
        assertTrue("a book that has never shown it gets it", app.qayyid.ui.shouldShowBackupPrompt(seen = false))
        assertFalse("dismissed for good", app.qayyid.ui.shouldShowBackupPrompt(seen = true))
    }
}
