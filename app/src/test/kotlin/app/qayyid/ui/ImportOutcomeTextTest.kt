package app.qayyid.ui

import app.qayyid.S
import app.qayyid.database.LedgerRepository
import app.qayyid.domain.SharedBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the merchant is told when a box file arrives. Before, every failure reached the screen as "this phone is not in
 * a box yet", including a file that was damaged and an import that threw. The line has to mean what it says, so a phone
 * without a box says so and every other failure says its own thing.
 */
class ImportOutcomeTextTest {
    @Test fun aPhoneWithoutABoxSaysThatAndNothingElse() {
        val (text, bad) = importOutcomeText(hasBox = false, outcome = null)
        assertEquals(S.boxImportNoBox, text)
        assertTrue("the line is shown as a failure", bad)
    }

    @Test fun anImportThatThrewIsAFailureNotAMissingBox() {
        val (text, bad) = importOutcomeText(hasBox = true, outcome = null)
        assertEquals("a phone that has a box must never be told it has none", S.boxImportFailed, text)
        assertTrue(bad)
    }

    @Test fun aRefusedFileKeepsItsOwnLine() {
        val corrupt = LedgerRepository.ImportOutcome(readError = SharedBox.ReadError.CORRUPT)
        val (text, bad) = importOutcomeText(hasBox = true, outcome = corrupt)
        assertEquals(S.boxImportCorrupt, text)
        assertTrue(bad)
        val foreign = LedgerRepository.ImportOutcome(readError = SharedBox.ReadError.FOREIGN_BOX)
        assertEquals(S.boxImportForeign, importOutcomeText(hasBox = true, outcome = foreign).first)
        val newer = LedgerRepository.ImportOutcome(readError = SharedBox.ReadError.NEWER_FORMAT)
        assertEquals(S.boxImportNewer, importOutcomeText(hasBox = true, outcome = newer).first)
    }

    @Test fun aFileWhoseEveryRowIsDatedAheadSaysTheClockNotThatNothingWasNew() {
        // Nothing applied because every row in the file is dated more than a day ahead of this phone. The head in front of
        // the rejection used to say "nothing new: everything in the file is already here", which was the one thing that was
        // not true, and it read as an import that had finished.
        val c = LedgerRepository.ImportCounts(
            entriesAdded = 0, entriesUpdated = 0, entriesAlreadyThere = 0, entriesKeptLocal = 0,
            entriesRejectedFuture = 3, partiesAdded = 0, partiesUpdated = 0, partiesRejectedFuture = 0,
            placementsAdded = 0, placementsVoided = 0, placementsAlreadyThere = 0, placementsKeptLocal = 0,
        )
        val (text, bad) = importResultText(LedgerRepository.ImportOutcome(counts = c))
        assertEquals("the rejection is the whole line: no head claiming a finished import", S.boxImportRejected(3), text)
        assertFalse("a clock guard is not a refusal of the file", bad)
        assertFalse("the clock is the reason, not that the file was already here", text.contains(S.boxImportNothing))
    }

    @Test fun aFileWhoseOnlyRefusalsArePartiesSaysTheSameThing() {
        val c = LedgerRepository.ImportCounts(
            entriesAdded = 0, entriesUpdated = 0, entriesAlreadyThere = 0, entriesKeptLocal = 0,
            entriesRejectedFuture = 0, partiesAdded = 0, partiesUpdated = 0, partiesRejectedFuture = 2,
            placementsAdded = 0, placementsVoided = 0, placementsAlreadyThere = 0, placementsKeptLocal = 0,
        )
        val (text, bad) = importResultText(LedgerRepository.ImportOutcome(counts = c))
        assertEquals(S.boxImportRejected(2), text)
        assertFalse("a clock guard is not a refusal of the file", bad)
    }

    @Test fun aRowRefusedForItsOwnDatesSaysThatAndNotThatItsClockIsAhead() {
        // The bad-date refusal used to arrive inside the clock total, so a merchant whose row simply had a broken date was told his row was
        // dated ahead of this phone and went looking at the other phone's clock.
        val c = LedgerRepository.ImportCounts(
            entriesAdded = 0, entriesUpdated = 0, entriesAlreadyThere = 0, entriesKeptLocal = 0,
            entriesRejectedFuture = 2, partiesAdded = 0, partiesUpdated = 0, partiesRejectedFuture = 0,
            placementsAdded = 0, placementsVoided = 0, placementsAlreadyThere = 0, placementsKeptLocal = 0,
            entriesRejectedBadDate = 2,
        )
        val (text, bad) = importResultText(LedgerRepository.ImportOutcome(counts = c))
        assertEquals("only the broken dates are named, and they are named for what they are", S.boxImportRejectedBadDate(2), text)
        assertFalse("neither reason is claimed for the other", text.contains(S.boxImportRejected(2)))
        assertFalse(bad)
    }

    @Test fun bothReasonsAreNamedWhenBothAreThere() {
        val c = LedgerRepository.ImportCounts(
            entriesAdded = 0, entriesUpdated = 0, entriesAlreadyThere = 0, entriesKeptLocal = 0,
            entriesRejectedFuture = 3, partiesAdded = 0, partiesUpdated = 0, partiesRejectedFuture = 0,
            placementsAdded = 0, placementsVoided = 0, placementsAlreadyThere = 0, placementsKeptLocal = 0,
            entriesRejectedBadDate = 1,
        )
        val (text, _) = importResultText(LedgerRepository.ImportOutcome(counts = c))
        assertTrue("the clock rows keep their own line, minus the bad-date one", text.contains(S.boxImportRejected(2)))
        assertTrue("and the broken date has its own", text.contains(S.boxImportRejectedBadDate(1)))
    }

    @Test fun noFailureEverReachesTheScreenAsAMissingBoxWhenThereIsOne() {
        val failures = listOf(
            null,
            LedgerRepository.ImportOutcome(readError = SharedBox.ReadError.CORRUPT),
            LedgerRepository.ImportOutcome(readError = SharedBox.ReadError.CHECKSUM),
            LedgerRepository.ImportOutcome(readError = SharedBox.ReadError.BAD_MAGIC),
            LedgerRepository.ImportOutcome(refusal = LedgerRepository.Refusal.LOCKED_ENTRY),
        )
        for (f in failures) {
            val (text, _) = importOutcomeText(hasBox = true, outcome = f)
            assertFalse("a phone with a box was told it has none: $text", text == S.boxImportNoBox)
        }
    }
}
