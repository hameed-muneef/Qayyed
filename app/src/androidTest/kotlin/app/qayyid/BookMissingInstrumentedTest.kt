package app.qayyid

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.data.Mode
import app.qayyid.ui.BookMissingScreen
import app.qayyid.ui.QayyidTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Item 12, the screen half: a personal book that is deleted, or present but unreadable, is NAMED on launch before anything can be
 * recorded, and the only way past it is the merchant's own tap (which is what writes the saved mode; the rule that a launch never
 * writes it is pinned by AppModeAccessTest on the JVM). These render the screen the launch shows, with the three facts the app
 * records: which book, whether the file is gone or unreadable, and how many cash rows outlived the ledger.
 */
@RunWith(AndroidJUnit4::class)
class BookMissingInstrumentedTest {
    @get:Rule val rule = createComposeRule()

    @Test fun aDeletedPersonalBookIsNamedAsMissing() {
        rule.setContent { QayyidTheme { BookMissingScreen(QayyidApp.ModeFallback(Mode.PERSONAL, unreadable = false, cashRows = 0), {}) } }
        rule.expectTagShown("book_missing_line", "deleted book")
        rule.expectTextIs("book_missing_line", S.modeMissingLine(S.modePersonal), "deleted book")
        rule.expectTagGone("book_missing_cash", "deleted book")
    }

    @Test fun aCorruptedPersonalBookIsNamedAsUnreadableNotAsMissing() {
        rule.setContent { QayyidTheme { BookMissingScreen(QayyidApp.ModeFallback(Mode.PERSONAL, unreadable = true, cashRows = 0), {}) } }
        rule.expectTextIs("book_missing_line", S.modeUnreadableLine(S.modePersonal), "corrupted book")
    }

    @Test fun cashRowsThatOutlivedTheBookAreNamedWithTheirCount() {
        rule.setContent { QayyidTheme { BookMissingScreen(QayyidApp.ModeFallback(Mode.PERSONAL, unreadable = false, cashRows = 3), {}) } }
        rule.expectTextIs("book_missing_cash", S.modeCashbookLeftBehind(S.modePersonal, 3), "cash rows left behind")
    }

    @Test fun theOnlyWayPastTheScreenIsTheMerchantsOwnTap() {
        var opened = 0
        rule.setContent { QayyidTheme { BookMissingScreen(QayyidApp.ModeFallback(Mode.PERSONAL, unreadable = false, cashRows = 0)) { opened++ } } }
        rule.expectTagShown("book_missing_open_other", "button")
        assertEquals("nothing was chosen before the tap", 0, opened)
        rule.onNodeWithTag("book_missing_open_other").performClick()
        assertEquals("one tap, one choice", 1, opened)
    }
}
