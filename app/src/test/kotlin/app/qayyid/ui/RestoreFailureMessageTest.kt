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
    @Test fun aFileFromTheOtherBookNamesThatBookAndTheWayToIt() {
        // Named, and with the next step: a merchant told only "this is the other book's" is left holding a sound file and no
        // idea what to do with it.
        val personal = app.qayyid.S.modePersonal
        assertEquals(app.qayyid.S.errWrongModeBook(personal) + " " + app.qayyid.S.errWrongModeAdvice(personal),
            restoreFailureMessage(WrongModeException(BackupMode.PERSONAL, BackupMode.BUSINESS)))
        val business = app.qayyid.S.modeBusiness
        assertEquals(app.qayyid.S.errWrongModeBook(business) + " " + app.qayyid.S.errWrongModeAdvice(business),
            restoreFailureMessage(WrongModeException(BackupMode.BUSINESS, BackupMode.PERSONAL)))
        assertNotEquals("not the generic check message", app.qayyid.S.errCheckFailed, restoreFailureMessage(WrongModeException(BackupMode.PERSONAL, BackupMode.BUSINESS)))
    }

    @Test fun aBookWithNoKeySaysSoInsteadOfBlamingTheFile() {
        val e = QayyidApp.ModeOpenFailedException(Mode.BUSINESS, IllegalStateException("no key"))
        assertEquals(app.qayyid.S.errRestoreNoKey, restoreFailureMessage(e))
        assertNotEquals(app.qayyid.S.errCheckFailed, restoreFailureMessage(e))
    }

    @Test fun aFileThatCancelsOneMovementTwiceSaysThatAndNotThatTheCheckFailed() {
        // Specific in the reader and generic on the screen was the gap: the sentence exists, and the merchant is the one who needs it.
        val e = app.qayyid.database.RestoreDoubleReversalException("e-42")
        assertEquals(S.errRestoreDoubleReversal, restoreFailureMessage(e))
        assertNotEquals("not the generic check message", S.errCheckFailed, restoreFailureMessage(e))
        assertNotEquals("and not the other cancellation refusal", S.errRestoreReversalNeedsVoid, restoreFailureMessage(e))
    }

    @Test fun theMessagesThatWereAlreadyRightStay() {
        assertEquals(app.qayyid.S.errWrongSecret, restoreFailureMessage(app.qayyid.backup.WrongSecretException()))
        assertEquals(app.qayyid.S.errCheckFailed, restoreFailureMessage(RuntimeException("something else")))
    }

    @Test fun aRestoreThatIsInPlaceAndOnlyFailedItsLastStepSaysThat() {
        // The files were swapped in and the marker could not be cleared: the book on the phone IS the restored one, and the next start finishes
        // the job. Telling the merchant the copy did not pass the check would send him to restore a file that is already in place.
        val e = app.qayyid.database.SwapIncompleteException("the restore finished but its marker could not be cleared: x", restoreFinished = true)
        assertEquals(app.qayyid.S.restoreFinishedCloseReopen, restoreCommitFailureMessage(e, bookCreatedHere = false))
        assertEquals("the same sentence whether or not this restore made the book", app.qayyid.S.restoreFinishedCloseReopen, restoreCommitFailureMessage(e, bookCreatedHere = true))
        assertNotEquals(app.qayyid.S.errCheckFailed, restoreCommitFailureMessage(e, bookCreatedHere = false))
        assertNotEquals(app.qayyid.S.errRestoreBookCreated, restoreCommitFailureMessage(e, bookCreatedHere = true))
    }

    @Test fun aSwapThatDidNotFinishKeepsTheOrdinarySentences() {
        val notFinished = app.qayyid.database.SwapIncompleteException("cannot complete the swap: x")
        // A commit that failed for another reason says the copy was sound and the book was not replaced: the old generic line
        // sent the merchant to restore a file that had already passed its check.
        assertEquals(app.qayyid.S.restoreCommitFailed, restoreCommitFailureMessage(notFinished, bookCreatedHere = false))
        assertEquals(app.qayyid.S.errRestoreBookCreated, restoreCommitFailureMessage(notFinished, bookCreatedHere = true))
        assertEquals(app.qayyid.S.errRestoreBookCreated, restoreCommitFailureMessage(RuntimeException("other"), bookCreatedHere = true))
        assertEquals(app.qayyid.S.restoreCommitFailed, restoreCommitFailureMessage(RuntimeException("other"), bookCreatedHere = false))
    }
}
