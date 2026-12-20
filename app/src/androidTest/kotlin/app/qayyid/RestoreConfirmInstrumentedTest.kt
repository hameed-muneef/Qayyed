package app.qayyid

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.backup.Qyb
import app.qayyid.database.RestoreSummary
import app.qayyid.ui.QayyidTheme
import app.qayyid.ui.RestoreConfirmBody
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

    /** Rates are not stored any more, so a restore says nothing about them at all. */
    @Test fun aCurrentFileSaysNothingAboutRates() {
        rule.setContent { QayyidTheme { Column { RestoreConfirmBody(summary(Qyb.FORMAT_VERSION), false) {} } } }
        rule.expectTagShown("restore_counts", "restore")
        rule.expectTagGone("restore_no_rates", "restore")
    }

    /**
     * The sentence that makes a restore the way out of a budgets file that cannot be read, asserted as drawn.
     *
     * The controller refuses to overwrite an unreadable budgets file for every ordinary caller and allows it for the restore;
     * the state that decides this line is currentBudgetsUnreadable(), which
     * BudgetPropagationTest.aRestoreIsTheWayOutOfABudgetsFileThatCannotBeRead pins on a real unreadable file. This is the other
     * end of that chain: the confirmation draws it before the tap. The file picker is still walked by hand, as this class's own
     * note says, so what is proved here is the screen after it.
     */
    @Test fun anUnreadableBudgetsFileSaysTheRestoreWillReplaceIt() {
        rule.setContent { QayyidTheme { Column { RestoreConfirmBody(summary(3), true, budgetsUnreadable = true) {} } } }
        rule.expectTagShown("restore_budgets_unreadable", "restore")
        rule.expectTextIs("restore_budgets_unreadable", S.restoreBudgetsUnreadable, "restore")
    }

    /** And a readable one says nothing about replacing: the sentence is about the unreadable file, not about restoring. */
    @Test fun aReadableBudgetsFileSaysNothingAboutReplacingIt() {
        rule.setContent { QayyidTheme { Column { RestoreConfirmBody(summary(3), true) {} } } }
        rule.expectTagGone("restore_budgets_unreadable", "restore")
    }

    @Test fun theReplaceWarningIsStillSaidOnItsOwn() {
        rule.setContent { QayyidTheme { Column { RestoreConfirmBody(summary(3), true) {} } } }
        rule.expectTagShown("replace_warning", "restore"); rule.expectTextIs("replace_warning", S.replaceWarning, "restore")
        rule.expectTagGone("restore_no_rates", "restore")
        rule.expectTagGone("restore_rate_count", "restore")
    }
}
