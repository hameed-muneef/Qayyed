package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.qayyid.data.Mode
import app.qayyid.QayyidApp
import app.qayyid.S
import app.qayyid.database.DatabaseSwap
import app.qayyid.database.DbKeyProblem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class KMode { HOME, RESTORE, START_OVER }

/**
 * Shown instead of the generic "cannot open" message when the database key is missing or unreadable (see DbKeyProblem).
 * Nothing here deletes data: restore swaps in a new key together with the backup's data (old files kept as previous-*),
 * and "start over" moves the old files aside as unreadable-* after a typed confirmation.
 * [attempts] counts the retries so far; for a temporary fault, restore and start over appear only after retrying did not help.
 */
@Composable
fun KeyRecoveryScreen(app: QayyidApp, bookMode: Mode, problem: DbKeyProblem, attempts: Int, onDone: () -> Unit) {
    // [bookMode] is captured by the caller WHEN THE PROBLEM WAS DETECTED, not read here at the tap: a switch between detection and the tap
    // must never set aside or restore the other book.
    val t = LocalTokens.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(KMode.HOME) }
    var typed by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val temporary = problem == DbKeyProblem.TEMPORARY
    // A restore that could not be finished: the key is fine and nothing was changed. Retry is the only action; restore and start over are
    // not offered, because start over would move the files aside while the marker stays and the next launch would run the same failing
    // completion again - a loop with no exit.
    val unfinished = problem == DbKeyProblem.UNFINISHED_RESTORE
    val offerOthers = !temporary || attempts >= 2

    if (mode == KMode.RESTORE) {
        RestoreScreen(app, hasData = false, onBack = { mode = KMode.HOME }, recovery = true, onRestored = onDone)
        return
    }

    androidx.activity.compose.BackHandler(enabled = mode == KMode.START_OVER) {
        if (!busy) { mode = KMode.HOME; typed = ""; err = null }
    }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(if (unfinished) S.keyUnfinishedTitle else S.keyProblemTitle, if (mode == KMode.START_OVER && !busy) ({ mode = KMode.HOME; typed = ""; err = null }) else null)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (mode == KMode.HOME && unfinished) {
                Text(S.keyUnfinishedBody, color = t.text, modifier = Modifier.testTag("key_body"))
                BigButton(S.keyRetry, "key_retry") {
                    app.retryUnopenable(bookMode)
                    onDone()
                }
            } else if (mode == KMode.HOME) {
                Text(S.keyProblemBody, color = t.text, modifier = Modifier.testTag("key_body"))
                if (temporary) Text(S.keyProblemTemp, color = t.textSecondary)
                if (temporary) BigButton(S.keyRetry, "key_retry") { onDone() }
                if (offerOthers) {
                    BigButton(S.keyRestore, "key_restore") { mode = KMode.RESTORE }
                    SoftButton(S.keyStartOver, "key_start_over", Modifier.fillMaxWidth()) { mode = KMode.START_OVER }
                }
            } else {
                Text(S.keyStartOverWarn, color = t.rust, modifier = Modifier.testTag("key_warn"))
                Text(S.keyStartOverType, color = t.textSecondary)
                OutlinedTextField(typed, { typed = it; err = null }, singleLine = true, shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("key_typed"))
                err?.let { Text(it, color = t.rust, modifier = Modifier.testTag("error")) }
                BigButton(S.keyStartOverConfirm, "key_start_go", color = t.rust, enabled = !busy && typed.trim() == S.keyStartOverWord) {
                    busy = true
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            try {
                                val m = bookMode
                                app.closeForSwap(m)
                                val dir = app.getDatabasePath(m.slot.db).parentFile!!
                                m.slot.setAside(dir, app.noBackupFilesDir) // this mode's database and key only, moved aside, never deleted
                                // [bookMode]'s states, not the active mode's: a switch between detection and the tap must not wipe the other book's.
                                runCatching { app.prefsOf(bookMode).clearReminderStates() }
                                true
                            } catch (e: Exception) { false }
                        }
                        onMain("keyRecovery") {
                            busy = false
                            if (ok) onDone() else err = S.keyActionFailed
                        }
                    }
                }
            }
        }
    }
}
