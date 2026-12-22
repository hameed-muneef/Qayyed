package app.qayyid.ui

import app.qayyid.data.Mode
import app.qayyid.data.BoxHistory
import app.qayyid.data.WriteFailure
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import app.qayyid.data.Snapshot
import app.qayyid.data.Store
import app.qayyid.database.LedgerRepository
import app.qayyid.domain.PersonSearch
import app.qayyid.domain.SharedBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * What one imported file did, in the words the merchant will read: what landed, that nothing was new, or why nothing was
 * applied. Pure, so every branch is tested without a screen.
 */
/** How many kept-local entries the import line names one by one; the rest are counted. */
const val KEPT_LISTED = 5

fun importResultText(r: LedgerRepository.ImportOutcome): Pair<String, Boolean> {
    // A clock-guard rejection is not a refusal of the file (the file was read whole and nothing was written), so it does not
    // turn the line into a failure; what it does change is the head in front of it, below.
    val bad = r.readError != null || r.refusal != null
    val text = when {
        r.readError == SharedBox.ReadError.BAD_MAGIC -> S.boxImportBadFile
        r.readError == SharedBox.ReadError.NEWER_FORMAT -> S.boxImportNewer
        r.readError == SharedBox.ReadError.SCALE -> S.boxImportScale
        r.readError == SharedBox.ReadError.CHECKSUM -> S.boxImportChecksum
        r.readError == SharedBox.ReadError.FOREIGN_BOX -> S.boxImportForeign
        r.readError != null -> S.boxImportCorrupt
        r.refusal == LedgerRepository.Refusal.PLACEMENT_CONFLICT -> S.boxImportPlacementClash
        r.refusal == LedgerRepository.Refusal.LOCKED_ENTRY -> S.boxImportLocked
        r.refusal == LedgerRepository.Refusal.PARTY_HAS_BALANCE -> S.boxImportPartyHasBalance
        r.refusal == LedgerRepository.Refusal.REVERSAL_NEEDS_VOID -> S.boxImportReversalNeedsVoid(r.refusedEntryRef.orEmpty())
        r.refusal != null -> S.boxImportFailed
        else -> {
            val c = r.counts!!
            val refused = c.entriesRejectedFuture + c.partiesRejectedFuture
            // The clock line must not swallow the rows whose dates are simply broken: those are counted inside the same rejection total, and a
            // merchant told his row was dated ahead of this phone when its date does not parse would go and look at the wrong phone.
            val badDates = c.entriesRejectedBadDate
            val refusedForClock = (refused - badDates).coerceAtLeast(0)
            // Rows left out because the row they depend on is not here yet: named with the way out, not folded into the clock
            // line and not silent.
            val excluded = c.entriesSkippedDependent + c.placementsSkipped
            val partiesOnly = c.entriesAdded == 0 && c.entriesUpdated == 0 && c.placementsAdded == 0 && c.placementsVoided == 0 &&
                (c.partiesAdded > 0 || c.partiesUpdated > 0)
            val news = r.reactivated.isNotEmpty() || r.cameBack.isNotEmpty() || r.keptActive.isNotEmpty()
            // With every row refused for its clock the rejected line is the whole message. The head that used to stand in
            // front of it said "nothing new: everything in the file is already here", which was the one thing that was not
            // true, and it read as a finished import.
            val head = if (c.nothingApplied && (refused > 0 || excluded > 0 || news)) ""
                else if (c.nothingApplied) S.boxImportNothing
                else if (partiesOnly) S.boxImportPartiesOnly else S.boxImportDone(c.entriesAdded, c.entriesUpdated)
            // The count says how many; the rows say which, so the merchant can open each one and compare it with the other phone.
            val listed = r.keptLocalRows.take(KEPT_LISTED)
            // The date in the app's own shape, never the stored ISO value.
            val keptRows = listed.joinToString("") { "\n" + app.qayyid.export.StatementCsv.dateText(it.date) + " · " + it.partyName + " · " + formatMinor(it.amountMinor, it.currency) + " " + S.currencyShort(it.currency) } +
                (if (c.entriesKeptLocal > listed.size) "\n" + S.boxImportKeptMore(c.entriesKeptLocal - listed.size) else "")
            val kept = if (c.entriesKeptLocal > 0) "\n" + S.boxImportKept(c.entriesKeptLocal) + keptRows else ""
            val rejected = if (refusedForClock > 0) "\n" + S.boxImportRejected(refusedForClock) else ""
            val rejectedDates = if (badDates > 0) "\n" + S.boxImportRejectedBadDate(badDates) else ""
            val relabelled = if (r.renumbered.isNotEmpty()) "\n" + S.boxImportRenumbered(r.renumbered) else ""
            val leftOut = if (excluded > 0) "\n" + S.boxImportExcluded(excluded) else ""
            val back = if (r.reactivated.isNotEmpty()) "\n" + S.boxImportReactivated(r.reactivated) else ""
            val came = if (r.cameBack.isNotEmpty()) "\n" + S.boxImportCameBack(r.cameBack) else ""
            val stayed = if (r.keptActive.isNotEmpty()) "\n" + S.boxImportKeptActive(r.keptActive) else ""
            (head + kept + rejected + rejectedDates + leftOut + relabelled + back + came + stayed).trimStart('\n')
        }
    }
    return text to bad
}

/**
 * What the screen says about an import that just came in, from the two facts the caller has: whether this phone is in a
 * box at all, and what the import answered (null when it threw before answering). "This phone has no box" is one case
 * and says only that; a file that was refused, damaged, foreign or from a newer app has its own line, and an import
 * that failed unexpectedly says it failed rather than sending the merchant to set up a box he already has.
 */
fun importOutcomeText(hasBox: Boolean, outcome: LedgerRepository.ImportOutcome?): Pair<String, Boolean> = when {
    !hasBox -> S.boxImportNoBox to true
    outcome == null -> S.boxImportFailed to true
    else -> importResultText(outcome)
}

/**
 * The shared box's screen, drawn from plain values so it can be rendered in a test without a database: the state comes in,
 * the actions go out. The live screen below owns the state, the controller and the two dialogs.
 */
@Composable
fun SharedBoxView(
    inBox: Boolean,
    boxName: String,
    code: String,
    name: String,
    onName: (String) -> Unit,
    joinCode: String,
    onJoinCode: (String) -> Unit,
    joinError: String?,
    createdCode: String?,
    members: List<Pair<String, String>>,
    ready: Int,
    handedOff: Boolean,
    unsentDays: Int = 0,
    /** True when the unsent count could not be read: the screen says so instead of showing a zero that reads as "nothing to send". */
    unsentFailed: Boolean = false,
    /** False when this book holds no record of what it handed to this box, so the screen says so instead of showing a zero. */
    historyKnown: Boolean = true,
    dayIso: String? = null,
    onPickToday: () -> Unit = {},
    onPickOtherDay: () -> Unit = {},
    sameNames: List<String> = emptyList(),
    result: Pair<String, Boolean>?,
    onCreate: () -> Unit,
    onJoin: () -> Unit,
    onCopy: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onLeave: () -> Unit,
    onBack: () -> Unit,
) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.boxTitle, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!inBox) {
                Text(S.boxOff, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("box_off"))
                Text(S.boxOffNote, color = t.textSecondary, fontSize = 13.sp)
                SectionTitle(S.boxCreate)
                OutlinedTextField(name, onName, singleLine = true, label = { Text(S.boxName) },
                    placeholder = { Text(S.boxNameHint) }, shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("box_name"))
                BigButton(S.boxCreate, "box_create", onClick = onCreate)
                createdCode?.let { c ->
                    Text(S.boxCreatedWith(isolate(c)), color = t.text, fontSize = 14.sp, modifier = Modifier.testTag("box_created"))
                    SoftButton(S.boxCopyCode, "box_copy", onClick = onCopy)
                }
                SectionTitle(S.boxJoin)
                OutlinedTextField(joinCode, onJoinCode, singleLine = true, label = { Text(S.boxCode) },
                    placeholder = { Text(S.boxCodeHint) }, shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("box_code"))
                joinError?.let { Text(it, color = t.rust, fontSize = 13.sp, modifier = Modifier.testTag("box_join_error")) }
                BigButton(S.boxJoin, "box_join", onClick = onJoin)
            } else {
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(boxName.ifEmpty { S.boxTitle }, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(isolate(code), color = t.textSecondary, fontSize = 16.sp, modifier = Modifier.testTag("box_code_value"))
                            SoftButton(S.boxCopyCode, "box_copy", onClick = onCopy)
                        }
                    }
                }

                SectionTitle(S.boxMembers)
                for ((who, whenSeen) in members) Text(S.boxMemberLastFile(who, whenSeen), color = t.text, fontSize = 14.sp)
                Text(S.boxMembersNote, color = t.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("box_members_note"))

                if (sameNames.isNotEmpty()) Text(S.boxSameNames(sameNames), color = t.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("box_same_names"))

                SectionTitle(S.boxExportSection)
                // The day the file is for: today unless the merchant picks a past one. A handoff can be cancelled and a row
                // can be left out on the other phone, and sending that day again is the way back from both, so the day is
                // the merchant's to choose here and nothing below it assumes today.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val todaySel = dayIso == null
                    val pastSel = dayIso != null
                    FilterChip(
                        selected = todaySel,
                        onClick = onPickToday,
                        label = { Text(S.dateToday, fontSize = 12.sp, fontWeight = if (todaySel) FontWeight.Bold else FontWeight.Medium) },
                        shape = RoundedCornerShape(10.dp),
                        colors = qChipColors(),
                        border = qChipBorder(todaySel),
                        modifier = Modifier.testTag("box_day_today"),
                    )
                    FilterChip(
                        selected = pastSel,
                        onClick = onPickOtherDay,
                        leadingIcon = { CalendarGlyph(if (pastSel) t.onNavy else t.textSecondary) },
                        label = { Text(dayIso?.let { isolate(app.qayyid.export.StatementCsv.dateText(it)) } ?: S.dateOther, fontSize = 12.sp, fontWeight = if (pastSel) FontWeight.Bold else FontWeight.Medium) },
                        shape = RoundedCornerShape(10.dp),
                        colors = qChipColors(),
                        border = qChipBorder(pastSel),
                        modifier = Modifier.testTag("box_day_other"),
                    )
                }
                Text(
                    when {
                        // After a handoff the same rows are still in the window: saying "ready to send" again reads as new work
                        // waiting. The count stays, the words say it was already sent, and the button stays live for a re-send.
                        handedOff && ready > 0 -> S.boxExportSentAlready(ready)
                        ready > 0 -> S.boxExportReady(ready)
                        dayIso == null -> S.boxExportNothing
                        else -> S.boxExportPastNothing
                    },
                    color = t.textSecondary, fontSize = 13.sp, modifier = Modifier.testTag("box_export_ready"),
                )
                BigButton(
                    if (dayIso == null) S.boxExport else S.boxExportDay(isolate(app.qayyid.export.StatementCsv.dateText(dayIso))),
                    "box_export", Modifier.fillMaxWidth(), enabled = ready > 0, onClick = onExport,
                )
                if (dayIso != null) Text(S.boxExportPastNote, color = t.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("box_export_past_note"))
                // A count that could not be read is not a count of zero: the old line printed nothing here, and the screen then read as
                // "no unsent days" over a read that failed (deep check, 22 Dec 2026).
                if (unsentFailed) Text(S.boxUnsentReadFailed, color = t.rust, fontSize = 12.sp, modifier = Modifier.testTag("box_unsent_failed"))
                else if (unsentDays > 0) Text(S.boxUnsentDays(unsentDays), color = t.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("box_unsent_days"))
                // A silent zero would claim "nothing was ever sent from here", which a phone that joined without a restore cannot know.
                if (!historyKnown) Text(S.boxHistoryUnknown, color = t.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("box_history_unknown"))
                if (handedOff) Text(S.boxExportHandedOff, color = t.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("box_export_handed_off"))

                result?.let { (text, bad) ->
                    Text(text, color = if (bad) t.rust else t.text, fontSize = 13.sp, modifier = Modifier.testTag("box_result"))
                }

                SoftButton(S.boxImport, "box_import", onClick = onImport)
                Text(S.boxImportHint, color = t.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("box_import_hint"))
                Spacer(Modifier.height(4.dp))
                SoftButton(S.boxLeave, "box_leave", onClick = onLeave)
            }
        }
    }
}

/**
 * The live screen: the controller, the day, the file picker, and the two dialogs. It never claims more than it knows, and
 * the owner's privacy line is the last thing between the merchant and a file that leaves the phone.
 *
 * Wording is provisional (see the marked block in Strings.kt) and pending the owner's approval.
 */
@Composable
fun SharedBoxScreen(snap: Snapshot, store: Store, onChanged: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as QayyidApp
    // The shared box is the business book's. In any other mode this screen has nothing to show and leaves at once, so a route
    // that still points here after a switch cannot reach the box.
    if (app.mode() != Mode.BUSINESS) { onBack(); return }
    val prefs = app.prefs
    val scope = rememberCoroutineScope()
    val identity = remember { PrefsBoxIdentity(prefs) }
    val ctl = remember(store, app.mode()) { SharedBoxController(ctx, store, identity, app.mode()) }
    // The day is read where it is used, never remembered at composition: a screen left open past midnight used to export the
    // previous day's file, and the file name carried the same wrong day.

    var boxId by remember { mutableStateOf(prefs.boxId) }
    var boxName by remember { mutableStateOf(prefs.boxName) }
    var name by remember { mutableStateOf("") }
    var joinCode by remember { mutableStateOf("") }
    // What the screen says about the last thing it did survives a rotation: a refused file used to come back with no reason at
    // all once the phone was turned, which reads exactly like a file that was never opened. Two plain values, because a Pair is
    // not something the saved state can hold.
    var created by rememberSaveable { mutableStateOf<String?>(null) }
    var joinError by rememberSaveable { mutableStateOf<String?>(null) }
    var askSend by remember { mutableStateOf(false) }
    var askLeave by remember { mutableStateOf(false) }
    var handedOff by rememberSaveable { mutableStateOf(false) }
    var ready by remember { mutableStateOf(0) }
    var unsentDays by remember { mutableStateOf(0) }
    /** The unsent read failed: said on the screen, never turned into a zero. */
    var unsentFailed by remember { mutableStateOf(false) }
    // False when this book holds no record of what it handed to this box: a phone that joined without a restore cannot know, and the
    // screen says so instead of showing a silent zero.
    var historyKnown by remember { mutableStateOf(true) }
    var resultLine by rememberSaveable { mutableStateOf<String?>(null) }
    var resultBad by rememberSaveable { mutableStateOf(false) }
    var members by remember { mutableStateOf(memberRows(prefs.boxMembersSeen())) }
    // The day the screen works on, ISO, or null for today. Today is never remembered: it is read where it is used, so a
    // screen left open past midnight cannot send yesterday under today's name.
    var pickedIso by rememberSaveable { mutableStateOf<String?>(null) }
    var askDay by remember { mutableStateOf(false) }

    /** The day the file is for, read at the moment it is used: the picked day, or today. */
    fun dayNow(): LocalDate = pickedIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()

    fun refreshReady() {
        scope.launch {
            // One day for the count and for the label: read once, here, so the two cannot disagree.
            val day = dayNow()
            val file = withContext(Dispatchers.IO) { ctl.exportDayChecked(day) }
            // changesIn is work, not state: it runs before the block, and only its number is written inside it.
            val changes = if (file is SharedBoxController.DayFile.Ready) withContext(Dispatchers.IO) { ctl.changesIn(file.text) } else 0
            val id = prefs.boxId
            // The days handed off live in the book now. This phone's old settings keys are moved into it here, once: dropping them
            // at upgrade would re-offer days that were already sent, which is the defect itself.
            val qApp = ctx.applicationContext as QayyidApp
            withContext(Dispatchers.IO) { runCatching { qApp.store().importBoxSentDaysFromPrefs(prefs) } }
            val sent = withContext(Dispatchers.IO) { runCatching { ctl.sentDays() }.getOrDefault(emptySet()) }
            // A box this book made has a history that is known, even with no days in it: the warning is for a box joined by code with
            // no restore behind it, and nowhere else.
            val createdHere = if (id != null) withContext(Dispatchers.IO) { runCatching { qApp.store().boxCreatedHere(id) }.getOrDefault(false) } else false
            // The result, not a defaulted number: a failed read must reach the screen as a failure.
            val unsentRead = if (id != null) withContext(Dispatchers.IO) { runCatching { ctl.unsentDays(LocalDate.now(), sent) } } else Result.success(0)
            onMain("boxRefreshReady") {
                unsentDays = unsentRead.getOrDefault(0)
                unsentFailed = unsentRead.isFailure
                historyKnown = BoxHistory.isKnown(inBox = id != null, sentDays = sent, createdHere = createdHere)
                ready = when (file) {
                    is SharedBoxController.DayFile.Ready -> changes
                    is SharedBoxController.DayFile.Failed -> { prefs.recordWriteFailure(file.cause); resultLine = S.boxExportFailed; resultBad = true; 0 }
                    else -> 0
                }
            }
        }
    }
    LaunchedEffect(boxId, pickedIso) { refreshReady() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            // The box identity is read once, before the import starts: "this phone has no box" is decided here and
            // nowhere else, so a file that was refused, damaged or threw cannot be reported as a missing box.
            val inBox = boxId?.isNotEmpty() == true
            val outcome = withContext(Dispatchers.IO) { runCatching { ctl.importFile(uri) }.getOrNull() }
            onMain("boxImportFile") {
                importOutcomeText(inBox, outcome).let { resultLine = it.first; resultBad = it.second }
                if (outcome?.ok == true) onChanged()
                members = memberRows(prefs.boxMembersSeen())
                refreshReady()
            }
        }
    }

    SharedBoxView(
        inBox = boxId != null,
        boxName = boxName,
        code = boxId ?: "",
        name = name,
        onName = { name = it },
        joinCode = joinCode,
        onJoinCode = { joinCode = it; joinError = null },
        joinError = joinError,
        createdCode = created,
        members = members,
        ready = ready,
        handedOff = handedOff,
        unsentDays = unsentDays,
        unsentFailed = unsentFailed,
        historyKnown = historyKnown,
        dayIso = pickedIso,
        onPickToday = { pickedIso = null; handedOff = false },
        onPickOtherDay = { askDay = true },
        sameNames = PersonSearch.duplicateNames(snap.parties.filter { it.archivedAt == null }.map { it.name }),
        result = resultLine?.let { it to resultBad },
        onCreate = {
            ctl.tryCreateBox(name).onSuccess { made ->
                created = made
                boxId = made
                boxName = prefs.boxName
                name = ""
            }.onFailure { resultLine = WriteFailure.report(it) { e -> prefs.recordWriteFailure(e) }; resultBad = true }
        },
        onJoin = {
            val joined = ctl.tryJoinBox(joinCode, "")
            joined.onFailure { resultLine = WriteFailure.report(it) { e -> prefs.recordWriteFailure(e) }; resultBad = true }
            if (joined.getOrNull() == true) {
                boxId = prefs.boxId
                boxName = prefs.boxName
                joinCode = ""
                joinError = null
            } else if (joined.isSuccess) {
                joinError = S.boxWrongCode
            }
        },
        onCopy = { boxId?.let { copyToClipboard(ctx, it) } ?: created?.let { copyToClipboard(ctx, it) } },
        onExport = { if (ready > 0) askSend = true },
        onImport = { runCatching { picker.launch(arrayOf("*/*")) } },
        onLeave = { askLeave = true },
        onBack = onBack,
    )

    if (askSend) {
        AlertDialog(
            onDismissRequest = { askSend = false },
            title = { Text(S.boxExportWarnTitle) },
            text = { Text(S.boxExportWarnText, modifier = Modifier.testTag("box_export_warn")) },
            confirmButton = {
                TextButton(onClick = {
                    askSend = false
                    scope.launch {
                        // One day for the text, the file name, the stamps and the sent-day record, read at the tap: the day
                        // the dialog was opened for, so a day picked before it is the day that leaves.
                        val on = dayNow()
                        val built = withContext(Dispatchers.IO) { ctl.exportDayChecked(on) to on }
                        val day = built.first
                        val text = (day as? SharedBoxController.DayFile.Ready)?.text
                        // The file and the send intent are disk work; only starting it touches the screen.
                        // A build failure and a send failure said the same thing before this change and still do.
                        // The milestone is the file written and the share intent launched without throwing; Android gives no delivery
                        // receipt, so a cancelled share sheet counts as sent. The stamps land here, never at build time.
                        val send = if (text != null) attempt {
                            withContext(Dispatchers.IO) {
                                ctl.whatsappSend(text, built.second).also { ctl.stampDay(built.second) }
                            }
                        } else null
                        onMain("boxShare") {
                            if (day is SharedBoxController.DayFile.Failed) { prefs.recordWriteFailure(day.cause); resultLine = S.boxExportFailed; resultBad = true }
                            if (send != null) {
                                // Straight into WhatsApp, never a chooser: the merchant was just told the file goes to a WhatsApp
                                // group. "Handed off" is claimed only when WhatsApp actually opened, and a phone without it says so.
                                val sent = send.mapCatching { intent -> ctl.startSend(intent) }
                                handedOff = sent.isSuccess
                                if (sent.isSuccess) ctl.markDaySent(built.second)
                                if (sent.isFailure) {
                                    val why = if (sent.exceptionOrNull() is android.content.ActivityNotFoundException) S.noWhatsapp else S.whatsappShareFailed
                                    resultLine = why; resultBad = true
                                }
                            }
                        }
                    }
                }) { Text(S.boxExportSend) }
            },
            dismissButton = { TextButton(onClick = { askSend = false }) { Text(S.boxCancel) } },
        )
    }
    if (askDay) {
        // A past day, picked from the calendar. Nothing in the future: a day that has not happened has nothing to send.
        PeriodDatePickerDialog(
            initialIso = pickedIso ?: LocalDate.now().minusDays(1).toString(),
            minIso = null,
            maxIso = LocalDate.now().toString(),
            onSelect = { iso ->
                // Today stays null so it is read when it is used, never fixed at the tap.
                pickedIso = if (iso == LocalDate.now().toString()) null else iso
                handedOff = false
                askDay = false
            },
            onClear = null,
            onDismiss = { askDay = false },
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
                    val left = ctl.tryLeaveBox()
                    left.onFailure { resultLine = WriteFailure.report(it) { e -> prefs.recordWriteFailure(e) }; resultBad = true }
                    if (left.isFailure) return@TextButton
                    boxId = null
                    boxName = ""
                    created = null
                    pickedIso = null
                    askDay = false
                    members = emptyList()
                    ready = 0
                    handedOff = false
                    resultLine = null; resultBad = false
                }) { Text(S.boxLeave) }
            },
            dismissButton = { TextButton(onClick = { askLeave = false }) { Text(S.boxCancel) } },
        )
    }
}

/** Device id to "name|date" becomes name and date for the list; a file from a phone that sent no name shows a short id. */
private fun memberRows(seen: Map<String, String>): List<Pair<String, String>> = seen.map { (id, value) ->
    val parts = value.split("|")
    val who = parts.getOrNull(0)?.ifEmpty { id.take(6) } ?: id.take(6)
    who to (parts.getOrNull(1) ?: "")
}

private fun copyToClipboard(ctx: android.content.Context, text: String) {
    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    cm.setPrimaryClip(android.content.ClipData.newPlainText("box", text))
}
