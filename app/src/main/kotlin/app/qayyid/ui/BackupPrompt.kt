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
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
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
    // One compact line: the prompt's own title and its two actions, so the book behind it stays visible. The body paragraph it used to
    // carry is the same text the backup screen shows, which is one tap away behind «اختيار مجلد». No word here is new.
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag("backup_banner")) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                if (personal) S.personalBackupPromptTitle else S.backupTitle,
                color = t.text, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            TextButton({ onPickFolder() }, modifier = Modifier.testTag("backup_prompt_pick")) { Text(S.personalBackupPromptPickFolder, fontSize = 12.sp) }
            TextButton({ onLater() }, modifier = Modifier.testTag("backup_prompt_later")) { Text(S.personalBackupPromptLater, fontSize = 12.sp) }
        }
    }
}
