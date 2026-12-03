package app.qayyid.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.QayyidApp
import app.qayyid.S
import app.qayyid.data.PrefsBoxIdentity
import app.qayyid.data.SharedBoxController
import app.qayyid.data.SharedBoxFiles
import app.qayyid.data.Snapshot
import app.qayyid.data.Store
import app.qayyid.database.LedgerRepository
import app.qayyid.domain.SharedBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * The shared box: the code, the people, and the two actions that make it work, sending today and taking a file in.
 *
 * The screen never claims more than it knows. The members list shows what arrived on this phone and says so; the export
 * card says how many operations today holds; the share sheet opens only after the owner's privacy line has been read and
 * confirmed, because that line is the last moment the merchant can decide not to send his customers' names and amounts
 * to a group.
 *
 * Wording is provisional (see the marked block in Strings.kt) and pending the owner's approval.
 */
@Composable
fun SharedBoxScreen(snap: Snapshot, store: Store, onChanged: () -> Unit, onBack: () -> Unit) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val app = ctx.applicationContext as QayyidApp
    val prefs = app.prefs
    val scope = rememberCoroutineScope()
    val identity = remember { PrefsBoxIdentity(prefs) }
    val ctl = remember(store) { SharedBoxController(ctx, store, identity) }
    val today = remember { LocalDate.now() }

    var boxId by remember { mutableStateOf(prefs.boxId) }
    var boxName by remember { mutableStateOf(prefs.boxName) }
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var created by remember { mutableStateOf<String?>(null) }
    var joinError by remember { mutableStateOf<String?>(null) }
    var askSend by remember { mutableStateOf(false) }
    var askLeave by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(0) }
    var result by remember { mutableStateOf<LedgerRepository.ImportOutcome?>(null) }
    var members by remember { mutableStateOf(prefs.boxMembersSeen()) }

    // How much today holds. Read off the main thread: it walks the book once.
    fun refreshReady() {
        scope.launch {
            val text = withContext(Dispatchers.IO) { runCatching { ctl.exportDay(today) }.getOrNull() }
            ready = text?.let { SharedBox.decode(it, boxId ?: "").file?.ops?.size } ?: 0
        }
    }
    androidx.compose.runtime.LaunchedEffect(boxId) { refreshReady() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val outcome = withContext(Dispatchers.IO) { runCatching { ctl.importFile(uri) }.getOrNull() }
                ?: LedgerRepository.ImportOutcome(readError = SharedBox.ReadError.CORRUPT)
            result = outcome
            members = prefs.boxMembersSeen()
            if (outcome.ok) onChanged()
            refreshReady()
        }
    }

    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.boxTitle, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (boxId == null) {
                Text(S.boxOff, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("box_off"))
                Text(S.boxOffNote, color = t.textSecondary, fontSize = 13.sp)
                SectionTitle(S.boxCreate)
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(S.boxName) },
                    placeholder = { Text(S.boxNameHint) }, shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("box_name"))
                BigButton(S.boxCreate, "box_create") {
                    val made = ctl.createBox(name)
                    created = made
                    boxId = made
                    boxName = prefs.boxName
                    name = ""
                }
                created?.let { c ->
                    Text(S.boxCreatedWith(isolate(c)), color = t.text, fontSize = 14.sp, modifier = Modifier.testTag("box_created"))
                    SoftButton(S.boxCopyCode, "box_copy") { copyToClipboard(ctx, c) }
                }
                SectionTitle(S.boxJoin)
                OutlinedTextField(code, { code = it; joinError = null }, singleLine = true, label = { Text(S.boxCode) },
                    placeholder = { Text(S.boxCodeHint) }, shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("box_code"))
                joinError?.let { Text(it, color = t.rust, fontSize = 13.sp, modifier = Modifier.testTag("box_join_error")) }
                BigButton(S.boxJoin, "box_join") {
                    if (ctl.joinBox(code, "")) {
                        boxId = prefs.boxId
                        boxName = prefs.boxName
                        code = ""
                        joinError = null
                    } else {
                        joinError = S.boxWrongCode
                    }
                }
            } else {
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(boxName.ifEmpty { S.boxTitle }, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(isolate(boxId!!), color = t.textSecondary, fontSize = 16.sp, modifier = Modifier.testTag("box_code_value"))
                            SoftButton(S.boxCopyCode, "box_copy") { copyToClipboard(ctx, boxId!!) }
                        }
                    }
                }

                SectionTitle(S.boxMembers)
                for ((id, seen) in members) {
                    val parts = seen.split("|")
                    val who = parts.getOrNull(0)?.ifEmpty { id.take(6) } ?: id.take(6)
                    val whenSeen = parts.getOrNull(1) ?: ""
                    Text(S.boxMemberLastFile(who, whenSeen), color = t.text, fontSize = 14.sp)
                }
                Text(S.boxMembersNote, color = t.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("box_members_note"))

                SectionTitle(S.boxExport)
                Text(if (ready == 0) S.boxExportNothing else S.boxExportReady(ready), color = t.textSecondary, fontSize = 13.sp,
                    modifier = Modifier.testTag("box_export_ready"))
                BigButton(S.boxExport, "box_export", Modifier.fillMaxWidth(), enabled = ready > 0) { askSend = true }
                if (sent) Text(S.boxExportHandedOff, color = t.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("box_export_handed_off"))

                result?.let { r -> ImportResultBlock(r, t) }

                SoftButton(S.boxImport, "box_import") { runCatching { picker.launch(arrayOf("*/*")) } }
                Spacer(Modifier.height(4.dp))
                SoftButton(S.boxLeave, "box_leave") { askLeave = true }
            }
        }
    }

    if (askSend) {
        AlertDialog(
            onDismissRequest = { askSend = false },
            title = { Text(S.boxExportWarnTitle) },
            text = { Text(S.boxExportWarnText, modifier = Modifier.testTag("box_export_warn")) },
            confirmButton = {
                TextButton(onClick = {
                    askSend = false
                    scope.launch {
                        val text = withContext(Dispatchers.IO) { runCatching { ctl.exportDay(today) }.getOrNull() }
                        if (text != null) {
                            runCatching { ctx.startActivity(ctl.shareIntent(text, today, S.boxExport)) }
                            sent = true
                        }
                    }
                }) { Text(S.boxExportSend) }
            },
            dismissButton = { TextButton(onClick = { askSend = false }) { Text(S.boxCancel) } },
        )
    }
    if (askLeave) {
        AlertDialog(
            onDismissRequest = { askLeave = false },
            title = { Text(S.boxLeave) },
            text = { Text(S.boxLeaveWarn) },
            confirmButton = {
                TextButton(onClick = {
                    askLeave = false
                    ctl.leaveBox()
                    boxId = null
                    boxName = ""
                    created = null
                    members = emptyMap()
                    ready = 0
                }) { Text(S.boxLeave) }
            },
            dismissButton = { TextButton(onClick = { askLeave = false }) { Text(S.boxCancel) } },
        )
    }
}

/** What one file did, in the words the merchant will read: the counts when it landed, the reason when it did not. */
@Composable
private fun ImportResultBlock(r: LedgerRepository.ImportOutcome, t: Tokens) {
    val text = when {
        r.readError == SharedBox.ReadError.BAD_MAGIC -> S.boxImportBadFile
        r.readError == SharedBox.ReadError.NEWER_FORMAT -> S.boxImportNewer
        r.readError == SharedBox.ReadError.CHECKSUM -> S.boxImportChecksum
        r.readError == SharedBox.ReadError.FOREIGN_BOX -> S.boxImportForeign
        r.readError != null -> S.boxImportCorrupt
        r.refusal == LedgerRepository.Refusal.LOCKED_ENTRY -> S.boxImportLocked
        r.refusal != null -> S.boxImportFailed
        else -> {
            val c = r.counts!!
            val head = if (c.nothingApplied && c.entriesRejectedFuture == 0 && c.partiesRejectedFuture == 0) S.boxImportNothing
            else S.boxImportDone(c.entriesAdded, c.entriesUpdated)
            val kept = if (c.entriesKeptLocal > 0) "\n" + S.boxImportKept(c.entriesKeptLocal) else ""
            val rejected = if (c.entriesRejectedFuture + c.partiesRejectedFuture > 0)
                "\n" + S.boxImportRejected(c.entriesRejectedFuture + c.partiesRejectedFuture) else ""
            head + kept + rejected
        }
    }
    val bad = r.readError != null || r.refusal != null
    Text(text, color = if (bad) t.rust else t.text, fontSize = 13.sp, modifier = Modifier.testTag("box_import_result"))
}

private fun copyToClipboard(ctx: android.content.Context, text: String) {
    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    cm.setPrimaryClip(android.content.ClipData.newPlainText("box", text))
}
