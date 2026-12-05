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
        handedOff: Boolean = false,
        result: Pair<String, Boolean>? = null,
        onCreate: () -> Unit = {},
        onExport: () -> Unit = {},
    ) = rule.setContent {
        QayyidTheme {
            SharedBoxView(
                inBox = inBox, boxName = "محل الحاج سالم", code = if (inBox) "ABCD2345" else "",
                name = "", onName = {}, joinCode = "", onJoinCode = {}, joinError = joinError,
                createdCode = createdCode, members = members, ready = ready, handedOff = handedOff, result = result,
                onCreate = onCreate, onJoin = {}, onCopy = {}, onExport = onExport, onImport = {}, onLeave = {}, onBack = {},
            )
        }
    }

    @Test fun outOfABoxTheScreenOffersBothWaysInAndSaysWhatABoxDoes() {
        view()
        rule.onNodeWithTag("box_off").assertIsDisplayed()
        rule.onNodeWithTag("box_name").assertIsDisplayed()
        rule.onNodeWithTag("box_create").assertIsDisplayed()
        rule.onNodeWithTag("box_code").assertIsDisplayed()
        rule.onNodeWithTag("box_join").assertIsDisplayed()
        rule.onNodeWithText(S.boxOffNote).assertIsDisplayed()
    }

    @Test fun aCodeThatWasRefusedSaysSoOnTheScreen() {
        view(joinError = S.boxWrongCode)
        rule.onNodeWithTag("box_join_error").assertIsDisplayed()
    }

    @Test fun theCodeIsShownAfterItIsMadeSoItCanBeCopied() {
        view(createdCode = "ABCD2345")
        rule.onNodeWithTag("box_created").assertIsDisplayed()
        rule.onNodeWithTag("box_copy").assertIsDisplayed()
    }

    @Test fun inABoxWithNothingToSendTheSendButtonIsOffAndTheScreenSaysWhy() {
        var tapped = false
        view(inBox = true, ready = 0, onCreate = {}, onExport = { tapped = true })
        rule.onNodeWithTag("box_export").assertIsNotEnabled()
        rule.onNodeWithText(S.boxExportNothing).assertIsDisplayed()
        rule.onNodeWithTag("box_export").performClick()
        assertTrue("the send must not open anything on an empty day", !tapped)
    }

    @Test fun inABoxWithADayReadyTheSendButtonWorks() {
        var tapped = false
        view(inBox = true, ready = 3, onExport = { tapped = true })
        rule.onNodeWithTag("box_export").assertIsEnabled()
        rule.onNodeWithText(S.boxExportReady(3)).assertIsDisplayed()
        rule.onNodeWithTag("box_export").performClick()
        assertTrue("the send must be reachable when there is something to send", tapped)
    }

    @Test fun theMembersListAlwaysCarriesTheNoteThatWeOnlyKnowWhatArrived() {
        view(inBox = true, members = listOf("هاتف سالم" to "2026-12-03"))
        rule.onNodeWithTag("box_members_note").assertIsDisplayed()
        rule.onNodeWithText(S.boxMemberLastFile("هاتف سالم", "2026-12-03")).assertIsDisplayed()
    }

    @Test fun aRefusedFileIsShownAsARefusal() {
        view(inBox = true, result = S.boxImportForeign to true)
        rule.onNodeWithTag("box_result").assertIsDisplayed()
        rule.onNodeWithText(S.boxImportForeign).assertIsDisplayed()
    }

    @Test fun afterWhatsappOpensTheScreenDoesNotClaimTheFileWasSent() {
        view(inBox = true, ready = 2, handedOff = true)
        rule.onNodeWithTag("box_export_handed_off").assertIsDisplayed()
        rule.onNodeWithText(S.boxExportHandedOff).assertIsDisplayed()
    }

    @Test fun theWayInIsStatedOnTheScreen() {
        view(inBox = true)
        rule.onNodeWithTag("box_import_hint").assertIsDisplayed()
        rule.onNodeWithText(S.boxImportHint).assertIsDisplayed()
    }
}
