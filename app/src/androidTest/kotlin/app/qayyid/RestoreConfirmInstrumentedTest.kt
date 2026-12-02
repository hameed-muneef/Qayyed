package app.qayyid

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.backup.Qyb
import app.qayyid.database.RestoreSummary
import app.qayyid.ui.QayyidTheme
import app.qayyid.ui.RestoreConfirmBody
import app.qayyid.ui.restoreRatesWarning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The warning that makes a clearing restore an agreed choice rather than a merge. It has to be on the screen for a file
 * written before the rates moved into the book, and absent for a file that carries them.
 *
 * These render the confirm body itself, so the sentence is asserted as displayed. The system file picker is the one step
 * of the restore that is still walked by hand; this is the screen after it.
 */
@RunWith(AndroidJUnit4::class)
class RestoreConfirmInstrumentedTest {
    @get:Rule val rule = createComposeRule()

    private fun summary(version: Int) =
        RestoreSummary(createdAt = 1L, counts = mapOf("party" to 2L, "ledger_entry" to 5L), accounts = 1, formatVersion = version)

    @Test fun anOlderFileSaysTheRatesWillBeCleared() {
        rule.setContent { QayyidTheme { Column { RestoreConfirmBody(summary(3), false) {} } } }
        rule.onNodeWithTag("restore_counts").assertIsDisplayed()
        rule.onNodeWithTag("restore_no_rates").assertIsDisplayed().assertTextEquals(S.restoreNoRates)
        // The sentence is a clearing warning, not a merge: it says the current rates are deleted.
        assertTrue(S.restoreNoRates.contains("تُحذف"))
        assertFalse(S.restoreNoRates.contains("دمج"))
    }

    @Test fun aCurrentFileSaysNothingAboutRates() {
        rule.setContent { QayyidTheme { Column { RestoreConfirmBody(summary(Qyb.FORMAT_VERSION), false) {} } } }
        rule.onNodeWithTag("restore_counts").assertIsDisplayed()
        rule.onNodeWithTag("restore_no_rates").assertDoesNotExist()
    }

    @Test fun theRatesSentenceAndTheReplaceWarningAreSeparate() {
        rule.setContent { QayyidTheme { Column { RestoreConfirmBody(summary(3), true) {} } } }
        rule.onNodeWithTag("restore_no_rates").assertIsDisplayed().assertTextEquals(S.restoreNoRates)
        rule.onNodeWithTag("replace_warning").assertIsDisplayed().assertTextEquals(S.replaceWarning)
        assertFalse(S.restoreNoRates == S.replaceWarning)
    }

    @Test fun theWarningIsChosenByTheFileVersion() {
        assertEquals(S.restoreNoRates, restoreRatesWarning(1))
        assertEquals(S.restoreNoRates, restoreRatesWarning(3))
        assertNull(restoreRatesWarning(Qyb.FORMAT_VERSION))
    }
}
