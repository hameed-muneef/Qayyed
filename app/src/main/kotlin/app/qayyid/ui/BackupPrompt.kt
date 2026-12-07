package app.qayyid.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.qayyid.S
import app.qayyid.data.Mode

/**
 * The one skippable prompt a book gets once, when it is on screen for the first time (backup_prompt_seen is a PER MODE pref). A book that
 * has just been made has no backup, and the key that opens it is wrapped in this phone's keystore rather than derived from the PIN, so an
 * unbacked book is unrecoverable if the phone dies. That is true of every book, not only the personal one.
 *
 * The personal book keeps its own approved wording. Any other book uses the app's general backup wording (the same strings the backup
 * screen already shows), because the personal wording names the personal mode and would be wrong there. Both offer a folder and the
 * automatic backup switch once; "لاحقًا" dismisses it for good, and Settings keeps both controls.
 */
fun shouldShowBackupPrompt(seen: Boolean): Boolean = !seen

@Composable
fun BackupPrompt(mode: Mode, onPickFolder: () -> Unit, onLater: () -> Unit) {
    val personal = mode == Mode.PERSONAL
    AlertDialog(
        onDismissRequest = { },
        title = { Text(if (personal) S.personalBackupPromptTitle else S.backupTitle) },
        text = {
            Text(
                if (personal) S.personalBackupPromptLine1 + "\n\n" + S.personalBackupPromptLine2
                else S.backupIntro + "\n\n" + S.neverBackedUp,
                modifier = Modifier.testTag("backup_prompt_body"),
            )
        },
        confirmButton = {
            TextButton({ onPickFolder() }, modifier = Modifier.testTag("backup_prompt_pick")) { Text(S.personalBackupPromptPickFolder) }
        },
        dismissButton = {
            TextButton({ onLater() }, modifier = Modifier.testTag("backup_prompt_later")) { Text(S.personalBackupPromptLater) }
        },
    )
}
