package app.qayyid.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
 *
 * The owner's call (12 Dec 2026): this is a banner on Home, not a dialog over it. A dialog covered the book he had just made and took the
 * screen until it was answered; the same words in a card at the top of Home say the same thing and leave the book usable behind them. No
 * new wording was written for it: the title, the body and both buttons are the strings this prompt already used.
 */
fun shouldShowBackupPrompt(seen: Boolean): Boolean = !seen

@Composable
fun BackupBanner(mode: Mode, onPickFolder: () -> Unit, onLater: () -> Unit) {
    val personal = mode == Mode.PERSONAL
    val t = LocalTokens.current
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("backup_banner")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (personal) S.personalBackupPromptTitle else S.backupTitle,
                color = t.text, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold,
            )
            Text(
                if (personal) S.personalBackupPromptLine1 + "\n\n" + S.personalBackupPromptLine2
                else S.backupIntro + "\n\n" + S.neverBackedUp,
                color = t.textSecondary, fontSize = 12.5.sp,
                modifier = Modifier.testTag("backup_prompt_body"),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton({ onPickFolder() }, modifier = Modifier.testTag("backup_prompt_pick")) { Text(S.personalBackupPromptPickFolder) }
                TextButton({ onLater() }, modifier = Modifier.testTag("backup_prompt_later")) { Text(S.personalBackupPromptLater) }
            }
        }
    }
}
