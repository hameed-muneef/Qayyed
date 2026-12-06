package app.qayyid.ui

import app.qayyid.QayyidApp
import app.qayyid.S
import app.qayyid.backup.BackupMode
import app.qayyid.data.Mode
import app.qayyid.database.WrongModeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * A refused restore has to say WHY. A file that belongs to the other book and a book with no key are both refusals that changed nothing, and
 * "the copy did not pass the check" sent the merchant to retype a password for a file that was intact.
 */
class RestoreFailureMessageTest {
    @Test fun aFileFromTheOtherBookNamesThatBook() {
        assertEquals(app.qayyid.S.errWrongModeBook(app.qayyid.S.modePersonal), restoreFailureMessage(WrongModeException(BackupMode.PERSONAL, BackupMode.BUSINESS)))
        assertEquals(app.qayyid.S.errWrongModeBook(app.qayyid.S.modeBusiness), restoreFailureMessage(WrongModeException(BackupMode.BUSINESS, BackupMode.PERSONAL)))
        assertNotEquals("not the generic check message", app.qayyid.S.errCheckFailed, restoreFailureMessage(WrongModeException(BackupMode.PERSONAL, BackupMode.BUSINESS)))
    }

    @Test fun aBookWithNoKeySaysSoInsteadOfBlamingTheFile() {
        val e = QayyidApp.ModeOpenFailedException(Mode.BUSINESS, IllegalStateException("no key"))
        assertEquals(app.qayyid.S.errRestoreNoKey, restoreFailureMessage(e))
        assertNotEquals(app.qayyid.S.errCheckFailed, restoreFailureMessage(e))
    }

    @Test fun theMessagesThatWereAlreadyRightStay() {
        assertEquals(app.qayyid.S.errWrongSecret, restoreFailureMessage(app.qayyid.backup.WrongSecretException()))
        assertEquals(app.qayyid.S.errCheckFailed, restoreFailureMessage(RuntimeException("something else")))
    }
}
