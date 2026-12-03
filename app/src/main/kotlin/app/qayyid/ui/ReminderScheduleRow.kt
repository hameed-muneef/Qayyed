package app.qayyid.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.QayyidApp
import app.qayyid.S
import app.qayyid.domain.CollectionReminders
import app.qayyid.domain.Side
import app.qayyid.data.Reminders
import java.time.LocalTime

/**
 * The reminder day and time for one customer account, next to the WhatsApp reminder it governs.
 *
 * Both are the merchant's own choice and neither is guessed: no day means any day the account is due, no time means
 * the default 09:00. Saving re-arms the alarms, because the times the app runs at are the set of times its accounts
 * are set to. Wording is provisional (see the marked block in Strings.kt).
 */
@Composable
fun ReminderScheduleRow(partyId: String, side: Side, currency: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val prefs = remember { (ctx.applicationContext as QayyidApp).prefs }
    val key = CollectionReminders.stateKey(partyId, side, currency)
    var state by remember(key) { mutableStateOf(prefs.reminderState(key)) }
    var open by remember { mutableStateOf(false) }
    var day by remember { mutableStateOf(state.dayOfWeek) }
    // The field holds what the merchant reads: a 12-hour time with ص/م. What is stored stays "HH:mm".
    var time by remember { mutableStateOf(Clock12.formatStored(state.timeOfDay ?: CollectionReminders.FIRE_TIME_LOCAL)) }
    var bad by remember { mutableStateOf(false) }

    val dayText = state.dayOfWeek?.let { S.reminderWeekdayNames.getOrNull(it - 1) } ?: S.reminderAnyDay
    val timeText = Clock12.formatStored(state.timeOfDay ?: CollectionReminders.FIRE_TIME_LOCAL)

    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(S.reminderDay + ": " + dayText + " · " + S.reminderTime + ": " + isolate(timeText), fontSize = 13.sp, modifier = Modifier.weight(1f))
        TextButton(onClick = {
            day = state.dayOfWeek
            time = Clock12.formatStored(state.timeOfDay ?: CollectionReminders.FIRE_TIME_LOCAL)
            bad = false
            open = true
        }) { Text(S.changeKind, fontSize = 13.sp) }
    }

    if (open) AlertDialog(
        onDismissRequest = { open = false },
        confirmButton = {
            TextButton(onClick = {
                val t = Clock12.parse(time)
                if (t == null) { bad = true; return@TextButton }
                prefs.setReminderSchedule(key, day, "%02d:%02d".format(t.hour, t.minute))
                state = prefs.reminderState(key)
                Reminders.schedule(ctx)
                open = false
            }) { Text(S.save) }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text(S.ok) } },
        title = { Text(S.reminderDay + " · " + S.reminderTime) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { day = null }, modifier = Modifier.testTag("rem_day_any")) { Text(S.reminderAnyDay, fontSize = 12.sp) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    // Seven names, ISO order Monday..Sunday; a tap selects, the selected one is bold.
                    S.reminderWeekdayNames.forEachIndexed { i, name ->
                        val iso = i + 1
                        TextButton(onClick = { day = iso }, modifier = Modifier.testTag("rem_day_$iso")) {
                            Text(name, fontSize = 11.sp, fontWeight = if (day == iso) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal)
                        }
                    }
                }
                OutlinedTextField(time, { time = it; bad = false }, singleLine = true, label = { Text(S.reminderTime) },
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().testTag("rem_time_input"))
                if (bad) Text(S.errTime, color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
        },
    )
}
