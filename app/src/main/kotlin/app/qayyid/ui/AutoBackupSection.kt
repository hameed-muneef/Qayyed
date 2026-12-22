package app.qayyid.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.QayyidApp
import app.qayyid.S
import app.qayyid.export.StatementCsv
import app.qayyid.backup.AutoBackup
import app.qayyid.data.BackupController
import app.qayyid.data.ScheduledBackup
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The scheduled-backup settings, inside the existing backup screen rather than a screen of its own: the merchant
 * already goes there to save a copy, so the nightly one lives beside it.
 *
 * The enable flow is the one [AutoBackup.enableAction] decides, so this file has no branch of its own that could
 * generate a new key over a folder that already holds backups: with files present it asks for the written-down key,
 * refuses a wrong one, says plainly when the files cannot be read, and offers the lost-key escape with its warning.
 * A shared-folder failure stays on screen until a shared write succeeds (the sticky marker), so the merchant can see
 * that the copy he thinks is in his folder is only inside the app.
 *
 * Wording is provisional (see the marked block in Strings.kt) and pending the owner's approval.
 */
@Composable
fun AutoBackupSection(mod: Modifier = Modifier) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as QayyidApp
    val ctl = remember { BackupController(app, app.mode()) }
    var on by remember { mutableStateOf(app.prefs.autoBackupOn) }
    var status by remember { mutableStateOf(app.prefs.autoBackupLastStatus) }
    var failedAt by remember { mutableStateOf(app.prefs.autoBackupSharedFailedAt) }
    var tree by remember { mutableStateOf(app.prefs.autoBackupTree) }
    var askKey by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    var newKey by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        status = app.prefs.autoBackupLastStatus
        failedAt = app.prefs.autoBackupSharedFailedAt
        tree = app.prefs.autoBackupTree
    }
    fun turnOn() {
        on = true
        app.prefs.autoBackupOn = true
        ScheduledBackup.schedule(ctx)
        refresh()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            ScheduledBackup.persistTree(ctx, app.mode(), uri)
            tree = uri.toString()
            msg = null
        }
    }

    Column(mod.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(S.autoBackupTitle, color = MaterialTheme.colorScheme.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(S.autoBackupToggle, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Switch(checked = on, onCheckedChange = { want ->
                if (!want) {
                    on = false; app.prefs.autoBackupOn = false; ScheduledBackup.schedule(ctx); refresh()
                } else {
                    val t = tree
                    if (t != null && ScheduledBackup.folderHasOurBackups(ctx, Uri.parse(t), app.mode())) { askKey = true; typed = ""; msg = null }
                    else { newKey = ctl.enableScheduledBackup(); turnOn() }
                }
            }, modifier = Modifier.testTag("auto_backup_switch"))
        }
        if (on) {
            Text(S.autoBackupKeep, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            SoftButton(S.autoBackupPickFolder, "auto_backup_pick", Modifier.fillMaxWidth()) { runCatching { picker.launch(null) } }
            val t = tree
            if (t == null) Text(S.autoBackupNoFolder, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            else Text(S.autoBackupFolder(Uri.parse(t).lastPathSegment ?: t), fontSize = 13.sp)
            when (status) {
                ScheduledBackup.STATUS_OK_TREE -> Text(S.autoBackupSavedTree, fontSize = 13.sp)
                ScheduledBackup.STATUS_OK_APP -> Text(S.autoBackupSavedApp, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.testTag("auto_backup_app_only"))
                ScheduledBackup.STATUS_FAILED -> Text(S.backupFailed, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }
            // The last run is a success and still missing a part: said on the screen that owns the setting, because a green status line
            // would otherwise read as a whole backup (main, 22 Dec 2026).
            if (app.prefs.autoBackupBudgetsOmittedAt > 0L)
                Text(S.backupWithoutBudgets, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.testTag("auto_backup_no_budgets"))
            // A chain that stopped must not look healthy: the status above says what the LAST run did, not when it was.
            // The rule and the two-day threshold live in AutoBackup.backupsStopped, tested there; this reads the rule.
            val lastOk = app.prefs.autoBackupLastAt
            if (AutoBackup.backupsStopped(lastOk, System.currentTimeMillis()))
                Text(S.autoBackupStale(AutoBackup.overdueDays(lastOk, System.currentTimeMillis())),
                    color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.testTag("auto_backup_stale"))
            if (failedAt != 0L) {
                val d = isolate(StatementCsv.dateText(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(failedAt))))
                Text(S.autoBackupSharedFailed(d), color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.testTag("auto_backup_shared_failed"))
            }
            SoftButton(S.autoBackupOff, "auto_backup_off", Modifier.fillMaxWidth()) {
                on = false; app.prefs.autoBackupOn = false; ScheduledBackup.schedule(ctx); refresh()
            }
            Text(S.autoBackupOffNote, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
        newKey?.let { k ->
            Text(S.recoveryKeyTitle, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(S.recoveryKeyExplain, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            // The same isolation, monospace and size the backup screen gives the key. Without them a key read in the wrong order is a
            // backup that will not open, and the merchant writes it down exactly as it is drawn here (deep check, 22 Dec 2026).
            Text(
                isolate(k),
                color = MaterialTheme.colorScheme.onSurface, fontSize = 18.sp,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("auto_backup_key"),
            )
            BigButton(S.keySaved, "auto_backup_key_saved") { newKey = null }
        }
        if (askKey) {
            Text(S.autoBackupAskKey, fontSize = 14.sp)
            // The typed key is Latin digits and dashes inside an Arabic screen: the same isolation the printed key gets, so the caret and
            // the characters cannot be laid out in a different order from the key he is copying.
            OutlinedTextField(typed, { typed = it; msg = null }, singleLine = true, shape = RoundedCornerShape(14.dp),
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth().testTag("auto_backup_key_input"))
            msg?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.testTag("auto_backup_msg")) }
            val t = tree
            BigButton(S.autoBackupToggle, "auto_backup_confirm") {
                if (t == null) { msg = S.autoBackupNoFolder; return@BigButton }
                when (AutoBackup.enableAction(true, typed.isNotBlank(), ScheduledBackup.checkRecoveryKeyForFolder(ctx, Uri.parse(t), app.mode(), typed.trim()))) {
                    AutoBackup.EnableAction.WITH_KEY -> {
                        if (ctl.enableScheduledBackupWith(typed.trim())) { askKey = false; msg = null; turnOn() }
                        else msg = S.autoBackupWrongKey
                    }
                    AutoBackup.EnableAction.REFUSE -> msg = S.autoBackupWrongKey
                    AutoBackup.EnableAction.UNREADABLE -> msg = S.autoBackupUnreadable
                    else -> msg = S.autoBackupAskKey
                }
            }
            SoftButton(S.autoBackupLostKey, "auto_backup_lost_key", Modifier.fillMaxWidth()) {
                msg = S.autoBackupLostKeyWarn
                newKey = ctl.enableScheduledBackup()
                askKey = false
                turnOn()
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}
