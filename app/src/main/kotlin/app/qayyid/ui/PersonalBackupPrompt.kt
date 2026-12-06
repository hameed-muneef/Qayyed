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
 * The one skippable prompt on the first entry into the personal mode. Personal starts with automatic backup OFF and no folder, and it never
 * inherits the business folder, so this offers a folder and the switch once. "لاحقًا" dismisses it for good through backup_prompt_seen, which
 * is a PER MODE pref, and Settings keeps both controls. The strings carry a PROVISIONAL WORDING marker until Hameed approves them.
 */
fun shouldShowPersonalBackupPrompt(mode: Mode, seen: Boolean): Boolean = mode == Mode.PERSONAL && !seen

@Composable
fun PersonalBackupPrompt(onPickFolder: () -> Unit, onLater: () -> Unit) {
    AlertDialog(
        onDismissRequest = { },
        title = { Text(S.personalBackupPromptTitle) },
        text = {
            Text(S.personalBackupPromptLine1 + "\n\n" + S.personalBackupPromptLine2, modifier = Modifier.testTag("personal_backup_prompt_body"))
        },
        confirmButton = {
            TextButton({ onPickFolder() }, modifier = Modifier.testTag("personal_backup_prompt_pick")) { Text(S.personalBackupPromptPickFolder) }
        },
        dismissButton = {
            TextButton({ onLater() }, modifier = Modifier.testTag("personal_backup_prompt_later")) { Text(S.personalBackupPromptLater) }
        },
    )
}
