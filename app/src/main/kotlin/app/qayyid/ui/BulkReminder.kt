package app.qayyid.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.S

/**
 * One message that reminds every debtor at once, for the merchant who would rather send one list to the group than open
 * twenty chats. His own item (batch of 3 Dec), and the only reminder the app did not have: the collection list and the profile
 * both remind one customer at a time.
 *
 * What it is not: a bulk send. Android gives an ordinary app no way to post into a WhatsApp group by itself, so the app writes
 * the message and hands it to the share sheet - the merchant picks the group and presses send, exactly as the end-of-day
 * summary does. Nothing leaves the phone until he does.
 *
 * The money rule is the app's own: each figure is that customer's open debt in that currency, one per currency, never summed
 * across currencies - a minor unit of one is not a minor unit of another.
 */
internal class BulkReminderLine(val name: String, val amounts: List<Pair<String, Long>>)

/** The message itself: a heading, then one line per customer. Empty rows give an empty message, which no caller sends. */
internal fun bulkReminderText(lines: List<BulkReminderLine>): String {
    if (lines.isEmpty()) return ""
    val body = lines.joinToString("\n") { line ->
        line.name + ": " + line.amounts.joinToString(" و ") { (currency, minor) ->
            formatMinor(minor, currency).filter { it != '\u2066' && it != '\u2069' } + " " + S.currencyShort(currency)
        }
    }
    return S.bulkReminderTitle + "\n" + body
}

/**
 * Opens the share sheet with [text] and nothing else. No file, no number, no permission: the same intent the merchant's own
 * share button would produce, and the choice of who receives it stays his.
 */
internal fun shareText(ctx: Context, text: String, subject: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
        putExtra(Intent.EXTRA_SUBJECT, subject)
    }
    ctx.startActivity(Intent.createChooser(send, subject).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/**
 * The button and its preview. The merchant reads the exact message before the sheet opens, because it is a message with his
 * customers' names and money in it, and a share sheet that appeared without it would be the app deciding what leaves the phone.
 */
@Composable
internal fun BulkReminderButton(lines: List<BulkReminderLine>, onMessage: (String) -> Unit) {
    val ctx = LocalContext.current
    var preview by remember(lines) { mutableStateOf(false) }
    val text = remember(lines) { bulkReminderText(lines) }
    if (text.isEmpty()) return
    SoftButton(S.bulkReminderAction, "bulk_reminder", Modifier.fillMaxWidth()) { preview = true }
    if (preview) {
        QayyidDialog(
            onDismiss = { preview = false },
            title = S.bulkReminderTitle,
            content = {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(text, fontSize = 13.sp, modifier = Modifier.testTag("bulk_reminder_preview"))
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        preview = false
                        runCatching { shareText(ctx, text, S.bulkReminderTitle) }
                            .onFailure { onMessage(S.noWhatsapp) }
                    },
                    modifier = Modifier.testTag("bulk_reminder_send"),
                ) { Text(S.bulkReminderShare) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { preview = false }, modifier = Modifier.testTag("bulk_reminder_cancel")) { Text(S.back) }
            },
        )
    }
}
