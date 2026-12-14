package app.qayyid

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.ui.QayyidTheme
import app.qayyid.ui.SharedBoxView
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The shared box's screen in its four states: out of a box, in a box with nothing to send, in a box with a day ready, and
 * after a file was refused. The states are passed in, so this runs without a database and without a partner.
 *
 * What matters here is what the screen refuses to say: the send button is off when the day is empty, the members note is
 * always present, and a refusal is shown as a refusal.
 */
@RunWith(AndroidJUnit4::class)
class SharedBoxScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun view(
        inBox: Boolean = false,
        createdCode: String? = null,
        joinError: String? = null,
        members: List<Pair<String, String>> = emptyList(),
        ready: Int = 0,
        dayIso: String? = null,
        handedOff: Boolean = false,
        result: Pair<String, Boolean>? = null,
        onCreate: () -> Unit = {},
        onExport: () -> Unit = {},
    ) = rule.setContent {
        QayyidTheme {
            SharedBoxView(
                inBox = inBox, boxName = "محل الحاج سالم", code = if (inBox) "ABCD2345" else "",
                name = "", onName = {}, joinCode = "", onJoinCode = {}, joinError = joinError,
                createdCode = createdCode, members = members, ready = ready, dayIso = dayIso, handedOff = handedOff, result = result,
                onCreate = onCreate, onJoin = {}, onCopy = {}, onExport = onExport, onImport = {}, onLeave = {}, onBack = {},
            )
        }
    }

    /**
     * After a handoff the window still holds the same rows. The count alone read as "new work waiting", so the screen says
     * the file was already sent, and the button stays live because a re-send is the recovery path for a cancelled handoff.
     */
    @Test fun afterAHandoffTheScreenSaysTheSameRowsWereAlreadySentAndKeepsTheResend() {
        view(inBox = true, ready = 3, handedOff = true)
        rule.expectTextIs("box_export_ready", S.boxExportSentAlready(3), "already sent")
        rule.expectEnabled("box_export", "re-send stays available")
    }

    @Test fun outOfABoxTheScreenOffersBothWaysInAndSaysWhatABoxDoes() {
        view()
        rule.expectTagShown("box_off", "box")
        rule.expectTagShown("box_name", "box")
        rule.expectTagShown("box_create", "box")
        rule.expectTagShown("box_code", "box")
        rule.expectTagShown("box_join", "box")
        rule.expectTextShown(S.boxOffNote, "box")
        // Both ways in, as words a person can read and pick: two tags would pass on a screen that drew two empty boxes. The words are
        // read on the button that carries the action, because «إنشاء صندوق» also titles the section above it and a text-on-screen
        // assertion finds both (run 49237593832).
        rule.expectTextContains("box_create", S.boxCreate, "box")
        rule.expectTextContains("box_join", S.boxJoin, "box")
    }

    @Test fun aCodeThatWasRefusedSaysSoOnTheScreen() {
        view(joinError = S.boxWrongCode)
        rule.expectTagShown("box_join_error", "box")
        // The refusal has to be the refusal. The tag alone passes on an error line that says nothing, or the wrong thing.
        rule.expectTextContains("box_join_error", S.boxWrongCode, "box")
    }

    @Test fun theCodeIsShownAfterItIsMadeSoItCanBeCopied() {
        view(createdCode = "ABCD2345")
        rule.expectTagShown("box_created", "box")
        rule.expectTagShown("box_copy", "box")
        // The reason the code is on screen is that the partner can read it and copy it, so the code itself and the copy control's
        // own words are what this case is about. Two tags would pass on a screen that made a code and never showed it.
        rule.expectTextContains("box_created", "ABCD2345", "box")
        rule.expectTextContains("box_copy", S.boxCopyCode, "box")
    }

    @Test fun inABoxWithNothingToSendTheSendButtonIsOffAndTheScreenSaysWhy() {
        var tapped = false
        view(inBox = true, ready = 0, onCreate = {}, onExport = { tapped = true })
        rule.expectDisabled("box_export", "box")
        rule.expectTextShown(S.boxExportNothing, "box")
        rule.tapTag("box_export", "box")
        assertTrue("the send must not open anything on an empty day", !tapped)
    }

    @Test fun inABoxWithADayReadyTheSendButtonWorks() {
        var tapped = false
        view(inBox = true, ready = 3, onExport = { tapped = true })
        rule.expectEnabled("box_export", "box")
        rule.expectTextShown(S.boxExportReady(3), "box")
        rule.tapTag("box_export", "box")
        assertTrue("the send must be reachable when there is something to send", tapped)
    }

    @Test fun theMembersListAlwaysCarriesTheNoteThatWeOnlyKnowWhatArrived() {
        view(inBox = true, members = listOf("هاتف سالم" to "2026-12-03"))
        rule.expectTagShown("box_members_note", "box")
        rule.expectTextShown(S.boxMemberLastFile("هاتف سالم", "2026-12-03"), "box")
    }

    @Test fun aRefusedFileIsShownAsARefusal() {
        view(inBox = true, result = S.boxImportForeign to true)
        rule.expectTagShown("box_result", "box")
        rule.expectTextShown(S.boxImportForeign, "box")
    }

    @Test fun afterWhatsappOpensTheScreenDoesNotClaimTheFileWasSent() {
        view(inBox = true, ready = 2, handedOff = true)
        rule.expectTagShown("box_export_handed_off", "box")
        rule.expectTextShown(S.boxExportHandedOff, "box")
    }

    @Test fun aPastDayIsOfferedNextToTodayAndSaysWhatReSendingItDoes() {
        view(inBox = true, ready = 2, dayIso = "2026-12-03")
        rule.expectTagShown("box_day_today", "box")
        rule.expectTagShown("box_day_other", "box")
        rule.expectTagShown("box_export_past_note", "box")
        rule.expectTextShown(S.boxExportPastNote, "box")
        rule.expectEnabled("box_export", "box")
    }

    @Test fun aPickedPastDayWithNothingInItSaysSoWithoutSayingToday() {
        view(inBox = true, ready = 0, dayIso = "2026-12-03")
        rule.expectDisabled("box_export", "box")
        rule.expectTextShown(S.boxExportPastNothing, "box")
    }

    @Test fun theWayInIsStatedOnTheScreen() {
        view(inBox = true)
        rule.expectTagShown("box_import_hint", "box")
        rule.expectTextShown(S.boxImportHint, "box")
    }
}
