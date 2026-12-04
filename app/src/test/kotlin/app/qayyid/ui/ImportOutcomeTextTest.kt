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
