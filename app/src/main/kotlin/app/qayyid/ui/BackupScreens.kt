package app.qayyid.ui

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.QayyidApp
import app.qayyid.S
import app.qayyid.data.WriteFailure
import app.qayyid.backup.BoundedRead
import app.qayyid.backup.DiskFullException
import app.qayyid.backup.CorruptBackupException
import app.qayyid.backup.NewerFormatException
import app.qayyid.backup.RecoveryKey
import app.qayyid.backup.Qyb
import app.qayyid.backup.Secret
import app.qayyid.backup.WrongSecretException
import app.qayyid.data.BackupController
import app.qayyid.data.FreshInstallRestore
import app.qayyid.data.Mode
import app.qayyid.database.RestoreFailedException
import app.qayyid.database.RestoreSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Round check mark badge for the "done" states. */
@Composable
private fun CheckDisc(color: androidx.compose.ui.graphics.Color) {
    Box(Modifier.size(72.dp).background(color.copy(alpha = 0.14f), androidx.compose.foundation.shape.CircleShape), Alignment.Center) {
        Text("✓", color = color, fontSize = 36.sp, fontWeight = FontWeight.Bold)
    }
}

private enum class Step { HOME, PASSWORD, KEY, WORKING, DONE, FAILED }

/** Backup: password, recovery key to write down, then pick a place to save. */
@Composable
fun BackupScreen(app: QayyidApp, onRestore: () -> Unit, onBack: () -> Unit) {
    val t = LocalTokens.current
    val ctl = remember { BackupController(app, app.mode()) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var step by remember { mutableStateOf(Step.HOME) }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var key by remember { mutableStateOf<ByteArray?>(null) }
    var saved by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<app.qayyid.data.BackupController.BackupResult?>(null) }
    var last by remember { mutableStateOf(ctl.lastBackupAt) }
    var failNote by remember { mutableStateOf<String?>(null) }
    // Read once when the screen opens: the budgets file does not change while this screen is up, and the read is a decode of one small file.
    val budgetsUnreadable = remember { ctl.budgetsUnreadable() }
    val fileName = remember { "qayyid-" + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) + ".qyb" }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        step = Step.WORKING
        scope.launch {
            // The password and the key are read on the click's thread, so the write uses the values at the click, and
            // undoFailed is a plain local here because the export lambda runs on a worker.
            val pwLocal = pw.toCharArray()
            val keyLocal = key
            var undoFailedLocal = false
            val outcome = attempt {
                withContext(Dispatchers.IO) {
                    ctl.export({ ctx.contentResolver.openOutputStream(uri, "w")!! }, pwLocal, keyLocal!!,
                        { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } },
                        previous = { (ctx.contentResolver.openInputStream(uri) ?: throw java.io.IOException("no stream")).use { it.readBytes() } },
                        restore = { old -> ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(old) } },
                        discard = { android.provider.DocumentsContract.deleteDocument(ctx.contentResolver, uri) },
                        onUndoFailed = { undoFailedLocal = true })
                }
            }
            onMain("backupExport") {
                outcome.onSuccess { r -> result = r; last = ctl.lastBackupAt; step = Step.DONE }
                    .onFailure { e ->
                        failNote = if (e is app.qayyid.data.UnreadableDocumentException) S.backupKeptUnread
                        else if (undoFailedLocal) S.backupWriteBackFailed else null
                        step = Step.FAILED
                    }
            }
        }
    }

    fun backFromBackup() {
        when (step) {
            Step.HOME, Step.DONE, Step.FAILED -> { key = null; pw = ""; pw2 = ""; onBack() }
            Step.WORKING -> {}
            else -> { err = null; step = Step.HOME }
        }
    }
    androidx.activity.compose.BackHandler(enabled = step != Step.HOME) { backFromBackup() }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.backupTitle, if (step == Step.WORKING) null else ::backFromBackup)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (step) {
                Step.HOME -> {
                    HeroCard(positive = last != 0L) {
                        Text(S.lastBackup, color = heroMuted(), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(6.dp))
                        Text(if (last == 0L) S.neverBackedUp else isolate(dateTimeText(last)),
                            color = if (last == 0L) t.amber else t.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.testTag("last_backup"))
                    }
                    Text(S.backupIntro, color = t.textSecondary, fontSize = 14.sp)
                    // Said before he taps, not only in the result: a backup taken now carries the ledger and the cashbook and leaves the
                    // budgets out, and the one thing he must not learn afterwards is which part is missing (main, 22 Dec 2026).
                    if (budgetsUnreadable) Text(S.backupWithoutBudgets, color = t.rust, fontSize = 14.sp, modifier = Modifier.testTag("backup_budgets_unreadable"))
                    BigButton(S.backupNow, "backup_now") { pw = ""; pw2 = ""; err = null; saved = false; step = Step.PASSWORD }
                    SoftButton(S.restoreTitle, "open_restore", Modifier.fillMaxWidth(), onClick = onRestore)
                    AutoBackupSection()
                }
                Step.PASSWORD -> {
                    OutlinedTextField(pw, { pw = it; err = null }, label = { Text(S.password) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().testTag("bk_pw"))
                    OutlinedTextField(pw2, { pw2 = it; err = null }, label = { Text(S.passwordAgain) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().testTag("bk_pw2"))
                    Text(S.passwordHint, color = t.textSecondary, fontSize = 14.sp)
                    err?.let { Text(it, color = t.rust, modifier = Modifier.testTag("error")) }
                    BigButton(S.next, "bk_next") {
                        when {
                            pw.length < 8 -> err = S.errShortPassword
                            pw != pw2 -> err = S.errMismatch
                            else -> { key = ctl.newRecoveryKey(); step = Step.KEY }
                        }
                    }
                }
                Step.KEY -> {
                    Text(S.recoveryKeyTitle, color = t.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Card { Text(isolate(RecoveryKey.format(key!!)), color = t.navy, fontSize = 18.sp, fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold, modifier = Modifier.testTag("recovery_key")) }
                    Text(S.recoveryKeyExplain, color = t.textSecondary, fontSize = 14.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(saved, { saved = it }, modifier = Modifier.semantics { contentDescription = S.keySaved }.testTag("key_saved"))
                        Text(S.keySaved, color = t.text)
                    }
                    BigButton(S.chooseLocation, "choose_location", enabled = saved) { picker.launch(fileName) }
                }
                Step.WORKING -> Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { Text(S.working, color = t.text, fontSize = 18.sp, modifier = Modifier.testTag("working")) }
                Step.DONE -> BackupDoneBody(result!!) { key = null; pw = ""; pw2 = ""; step = Step.HOME }
                Step.FAILED -> {
                    Text(S.backupFailed, color = t.rust, fontSize = 18.sp, modifier = Modifier.testTag("backup_failed"))
                    failNote?.let { Text(it, color = t.rust, fontSize = 15.sp, modifier = Modifier.testTag("backup_fail_note")) }
                    // A failed backup on a book whose budgets file will not open: the reason and the way out are said here, not left to a
                    // log line. The backup itself no longer fails because of the budgets, so this names the file that is broken and what to
                    // do about it, beside whatever else failed (main, 22 Dec 2026).
                    if (budgetsUnreadable) Text(S.backupFailedBudgetsReason, color = t.rust, fontSize = 15.sp, modifier = Modifier.testTag("backup_fail_budgets"))
                    BigButton(S.back, "bk_back") { key = null; pw = ""; pw2 = ""; step = Step.HOME }
                }
            }
        }
    }
}

/**
 * The done state of a backup: what was written, and when it was written without the budgets, which part is missing.
 *
 * Pulled out of the screen so the sentence can be asserted as displayed and not only as chosen, the way the restore confirm screen is
 * (RestoreConfirmBody). A result that dropped the budgets without saying so looks exactly like a complete backup.
 */
@Composable
internal fun BackupDoneBody(result: app.qayyid.data.BackupController.BackupResult, onDone: () -> Unit) {
    val t = LocalTokens.current
    val sum = result.summary
    CheckDisc(if (result.verified) t.teal else t.amber)
    Text(S.backupDone, color = t.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("backup_done"))
    Text(if (result.verified) S.verifiedBadge else S.notVerified, color = if (result.verified) t.teal else t.amber)
    Text(S.entriesCount(sum.counts["ledger_entry"] ?: 0L), color = t.textSecondary)
    // The part that was left out, at the moment the result is read. Not folded into the line above and not only on the settings screen:
    // a backup that is missing the plans is still a backup, and he has to know which one he is holding (main, 22 Dec 2026).
    if (result.budgetsOmitted) Text(S.backupWithoutBudgets, color = t.rust, fontSize = 15.sp, modifier = Modifier.testTag("backup_budgets_omitted"))
    BigButton(S.done, "bk_done", onClick = onDone)
}

/**
 * The sentence a restore shows when the file predates the shared box (format below 5) and this phone has a box: the
 * restore replaces the whole book, the box is not in the file, so it is gone and has to be set up again.
 */
fun restoreBoxWarning(formatVersion: Int, thisPhoneHasABox: Boolean): String? =
    if (thisPhoneHasABox && formatVersion < Qyb.BOX_FROM_VERSION) S.restoreNoBox else null

/**
 * The sentence a restore shows when the file is older than payment placements. The totals still balance, but which debts look
 * paid is decided again from the oldest debt up, so a debt that was covered can come back open. Shown before the tap, never after.
 */
fun restorePlacementWarning(formatVersion: Int): String? =
    if (formatVersion < Qyb.PLACEMENTS_FROM_VERSION) S.restoreNoPlacements else null

/** The line the confirm screen gives about the cashbook: the backup either carries one (it replaces this phone's) or not (this phone's stays). */
fun restoreReactivatedLine(names: List<String>): String? = if (names.isEmpty()) null else S.restoreReactivated(names)

fun restoreCashbookLine(backupHasCashbook: Boolean): String = if (backupHasCashbook) S.restoreHasCashbook else S.restoreNoCashbook

/**
 * Whether the restore cleared the budgets file, which is what the result's line is about. The value is the summary's own
 * record and nothing else: a record that is there means budgets came back, and no record means the old ones went with the
 * book they described. Held here rather than inline at the screen, so a case can hold the expression the merchant's line
 * depends on - inverted, it told him nothing and every wording case still passed.
 */
fun budgetsClearedByRestore(summary: RestoreSummary?): Boolean = summary?.budgets == null

/**
 * The lines of the done state: a restore that did not apply its cashbook never reads as a plain success. A backup that
 * carried no budgets clears the budgets file, and the backup itself worked, so the result says what happened there and
 * then rather than leaving it to a screen he may never open.
 */
fun restoreDoneLines(cashbookApplied: Boolean, budgetsCleared: Boolean = false, budgetsRefusedUnreadable: Boolean = false, budgetsClearRefusedUnreadable: Boolean = false, budgetsNotWritten: Boolean = false): List<String> = buildList {
    if (cashbookApplied) add(S.restoredDone) else { add(S.restoredCashNotApplied); add(S.cashFileKept) }
    if (budgetsCleared) add(S.budgetsRestoreCleared)
    // The budgets file there could not be read, so the restore did not replace it: the one thing he must not learn later, on a
    // screen he may never open (audit, 20 Dec 2026).
    // Two sentences, not one: "the backup's budgets were not written" and "your file could not be read so it was not cleared" are
    // different facts, and a backup with no budgets was being told the first when the second was true.
    if (budgetsRefusedUnreadable) add(if (budgetsClearRefusedUnreadable) S.budgetsRestoreNotCleared else S.budgetsRestoreRefused)
    // The book came back, the budgets did not, and the old ones stayed: a half-installed restore that says nothing is the one outcome a
    // merchant cannot discover by looking (main, 22 Dec 2026).
    if (budgetsNotWritten) add(S.budgetsRestoreNotWritten)
}

/**
 * What a restore shows before it replaces the book: the counts, and every warning that applies to this file.
 * Split out of [RestoreScreen] so the warnings can be asserted as displayed, not only as chosen.
 */
@Composable
internal fun RestoreConfirmBody(summary: RestoreSummary, hasData: Boolean, hasBox: Boolean = false, budgetsUnreadable: Boolean = false, onCommit: () -> Unit) {
    val t = LocalTokens.current
    HeroCard(positive = true) {
        Text(S.restoreSummary, color = heroMuted(), fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        Text(S.partiesCount(summary.counts["party"] ?: 0L) + " · " + S.entriesCount(summary.counts["ledger_entry"] ?: 0L), color = t.text, fontSize = 20.sp,
            fontWeight = FontWeight.Bold, modifier = Modifier.testTag("restore_counts"))
        Spacer(Modifier.height(4.dp))
        Text(S.verifiedBadge, color = heroTeal())
    }
    restoreBoxWarning(summary.formatVersion, hasBox)?.let {
        Text(it, color = t.rust, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("restore_no_box"))
    }
    restorePlacementWarning(summary.formatVersion)?.let {
        Text(it, color = t.rust, fontSize = 14.sp, modifier = Modifier.testTag("restore_no_placements"))
    }
    Text(restoreCashbookLine(summary.cashbook != null), color = t.text, fontSize = 14.sp, modifier = Modifier.testTag("restore_cashbook_line"))
    // The budgets file is replaced by this restore, or cleared when the backup carries none. Said here, at the moment he can still say
    // no, and not only on the Budgets banner afterwards (audit, 19 Dec 2026).
    Text(
        if (summary.budgets != null) S.restoreHasBudgets else S.restoreNoBudgets,
        color = t.rust, fontSize = 14.sp, modifier = Modifier.testTag("restore_budgets_line"),
    )
    // And what will happen to the file that is there now: a file this build cannot read is not replaced, and he is told before the
    // tap rather than after it (audit, 20 Dec 2026).
    // The announcement is here, on the screen where he can still say no, for both halves: a backup that carries budgets replaces the file,
    // and a backup that carries none leaves an unreadable file exactly as it is rather than clearing it (main, 22 Dec 2026).
    if (budgetsUnreadable) Text(
        if (summary.budgets != null) S.restoreBudgetsUnreadable else S.restoreBudgetsKeptUnreadable,
        color = t.rust, fontSize = 14.sp, modifier = Modifier.testTag("restore_budgets_unreadable"),
    )
    if (summary.reactivated.isNotEmpty()) Text(restoreReactivatedLine(summary.reactivated)!!, color = t.rust, fontSize = 14.sp, modifier = Modifier.testTag("restore_reactivated"))
    if (hasData) Text(S.replaceWarning, color = t.rust, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("replace_warning"))
    // A backup with no budgets deletes his, so the button says so and the choice is on the control he presses, not only in the line
    // above it (his words, 19 Dec 2026).
    // The label says what the tap will do. With an unreadable file and a backup that carries no budgets the restore does NOT delete his
    // budgets, so the delete label would promise the one thing the commit now refuses.
    val clearsBudgets = summary.budgets == null && !budgetsUnreadable
    BigButton(
        if (clearsBudgets) S.restoreAndDeleteBudgets else S.replaceNow,
        "rs_commit", color = t.rust, onColor = t.onRust, onClick = onCommit,
    )
}

internal enum class RStep { PICK, SECRET, WORKING, CONFIRM, DONE }

/**
 * The restore screen's completion state, saved across a recreation.
 *
 * Two values and nothing else: which step the screen is on, and what the commit said about the cash book. Both used to be plain `remember`,
 * so a recreation returned the merchant to file selection as though the restore had never run, and dropped the line that says the cash book
 * was not applied. The password is deliberately not here - see the note on `secret` in the screen - so a recreation still asks for it again.
 */
internal class RestoreProgress(step: RStep = RStep.PICK, cashApplied: Boolean = true) {
    val stepState = mutableStateOf(step)
    val cashAppliedState = mutableStateOf(cashApplied)

    companion object {
        /** Saved as the step's name and the cash-book answer: no object, no file, no secret. */
        val Saver: Saver<RestoreProgress, Any> = listSaver(
            save = { listOf(it.stepState.value.name, it.cashAppliedState.value) },
            restore = { saved ->
                val name = saved.getOrNull(0) as? String
                val cash = saved.getOrNull(1) as? Boolean
                RestoreProgress(
                    step = RStep.values().firstOrNull { it.name == name } ?: RStep.PICK,
                    cashApplied = cash ?: true,
                )
            },
        )
    }
}

/**
 * What a failed restore says. It is a function of the exception alone so it can be tested without a screen, and because the sentence is the
 * whole point: a file that belongs to the other book and a book with no key are both REFUSALS that changed nothing, and telling the merchant
 * "the copy did not pass the check" sends him to retype a password for a file that is intact.
 */
/**
 * Which of the restore reader's refusals a merchant can act on.
 *
 * The kind comes from the reader's own closed set (RestoreRefusalKind), not from matching on the code text: the code used to be derived from the
 * reason, so it varied with the data (a currency code, a table name) and a text match would silently fall through for a book with a different
 * currency. DAMAGED and INCONSISTENT both mean "restore another copy", and the second says why a file that looked fine was refused. INTERNAL is
 * this app's own state or an invariant: the generic line, because a merchant cannot act on it and a sentence would only make him retry the same
 * file.
 */
/**
 * The line a refused restore leaves in the ring of the book it was for: the kind, the time, the exception's class and its stable code, and
 * never the reader's reason text - that buffer is stored unencrypted and a reason can name a table, a currency or a row.
 *
 * It was two lines inside the restore screen's catch block. They are here so a case can drive the screen's own recording instead of a copy of
 * it: a test that repeats the two lines proves the copy, and the copy is the thing that cannot break. What the extraction does NOT give is a
 * guarantee that the screen keeps calling it - deleting the call site would still leave this function and its case green. Only the file-picker
 * step, which a Compose test cannot drive, would catch that.
 */
internal fun recordRestoreRefusal(app: QayyidApp, mode: Mode, e: Throwable, at: Long = System.currentTimeMillis()) {
    runCatching {
        val line = WriteFailure.logLine(e, at)
        app.prefsOf(mode).recordStartupFailure(line)
    }
}

internal fun restoreFailureMessage(e: Throwable): String = when (e) {
    is WrongSecretException -> S.errWrongSecret
    is NewerFormatException -> S.errNewer
    is CorruptBackupException -> S.errCorrupt
    // A confirmed full disk is the only case that may say "no space", and it says it in the reviewer's own words.
    is DiskFullException -> S.errRestoreNoSpace
    is app.qayyid.data.CashbookStillWaitingException -> S.errCashbookStillWaiting
    // The file's own book is named: "this file is the other book's" is a fact the merchant can act on, not a damaged file.
    // The file's own book is named, and so is the way to it: a merchant who is told only "this is the other book's" is left
    // holding a sound file with no next step.
    is app.qayyid.database.WrongModeException -> {
        val book = if (e.found == app.qayyid.backup.BackupMode.PERSONAL) S.modePersonal else S.modeBusiness
        S.errWrongModeBook(book) + " " + S.errWrongModeAdvice(book)
    }
    // The lost-key case: this book cannot be opened at all until the key screen is used, so the password step is not where it ends.
    is app.qayyid.QayyidApp.ModeOpenFailedException -> S.errRestoreNoKey
    // The void-before-reverse rule: the file cancels a row that still carries a placement in the same file. Nothing is
    // applied, and the merchant is told which kind of inconsistency stopped it rather than "the copy did not pass".
    is app.qayyid.database.RestoreReversalNeedsVoidException -> S.errRestoreReversalNeedsVoid
    // The same entry cancelled twice in one file. Specific in the reader since the reader learned to count it, and swallowed here until now:
    // a refusal the log can name and the screen cannot is the same as an unnamed one to the person reading it.
    is app.qayyid.database.RestoreDoubleReversalException -> S.errRestoreDoubleReversal
    // The phone, not the file: the restore reader now lets a storage failure keep its own type, and the merchant's line has to match it -
    // "the copy did not pass the check" would send him to restore a sound file when what he needs is space or a readable disk.
    // The file carries a row it already has: a fact about the file the merchant can act on, not a database constraint name and not
    // "the copy did not pass the check".
    is app.qayyid.database.RestoreDuplicateRowException -> S.errRestoreDuplicateRow
    // The phone, not the file - but NOT the low-space advice unless the disk is confirmed full (DiskFullException above owns that sentence).
    // An IO or SQLite failure can be a revoked permission, a cloud file that would not open or a corrupt file, and telling a merchant to free
    // space when that is not the problem sends him to fix the wrong thing.
    is java.io.IOException, is android.database.sqlite.SQLiteException -> S.errRestoreStorage
    // The reader's own refusals, told apart by the kind its closed set declares. Everything internal keeps the generic line on purpose.
    is RestoreFailedException -> when (e.refusal?.kind) {
        // One action for both, and the same sentence shape: restore another saved copy.
        app.qayyid.database.RestoreRefusalKind.DAMAGED -> S.errRestoreDamaged
        app.qayyid.database.RestoreRefusalKind.INCONSISTENT -> S.errRestoreInconsistent
        // Our state or our invariant: it says the restore did not happen and does not blame the merchant's copy.
        app.qayyid.database.RestoreRefusalKind.INTERNAL, null -> S.errRestoreInternal
    }
    else -> S.errCheckFailed
}

/**
 * What a failed COMMIT says. A restore that put the files in place and then could not clear its own marker is not a failed restore: the book on
 * the phone is the restored one and the next start finishes the last step, so "the copy did not pass the check" would send the merchant to
 * restore a file that is already in place. A fresh-install restore that made the book is a third case: the book exists and can be restored into.
 */
internal fun restoreCommitFailureMessage(e: Throwable, bookCreatedHere: Boolean): String = when {
    e is app.qayyid.database.SwapIncompleteException && e.restoreFinished -> S.restoreFinishedCloseReopen
    bookCreatedHere -> S.errRestoreBookCreated
    // Not a failed check: the copy decrypted and verified, and the move onto the book failed. Saying "the copy did not pass the
    // check" sends the merchant to restore a sound file again, when the thing that failed was the swap.
    else -> S.restoreCommitFailed
}

/** Restore: pick the file, give the password or recovery key, see what is inside, confirm, replace. */
@Composable
fun RestoreScreen(app: QayyidApp, hasData: Boolean, onBack: () -> Unit, recovery: Boolean = false, onRestored: () -> Unit) {
    val t = LocalTokens.current
    // Captured once, before anything is made: a fresh-install restore creates the personal mode in prepare() and only makes it ACTIVE after
    // commit() succeeded, and the failure sentence has to know whether this restore was the one that made the book.
    val hadAnyModeAtStart = remember { app.hasAnyMode() }
    // Rebuilt when a fresh-install restore makes the personal mode: a controller acts on one mode's files, so it follows the mode this restore
    // goes into. Every other path keeps the active mode, and the ordinary mode check decides.
    var ctlMode by remember { mutableStateOf(app.mode()) }
    val ctl = remember(ctlMode) { BackupController(app, ctlMode) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    // Saved, not merely remembered: a recreation during the completion step used to drop the merchant back to file selection, as if the
    // restore had never happened, and erased the warning that the cash book was not applied. The password stays out of saved state on
    // purpose (see the comment on `secret`).
    val progress = rememberSaveable(saver = RestoreProgress.Saver) { RestoreProgress() }
    var step by progress.stepState
    var bytes by remember { mutableStateOf<ByteArray?>(null) }
    var useKey by remember { mutableStateOf(false) }
    // Deliberately NOT rememberSaveable: a typed password is not written into saved instance state, so a recreate clears it
    // and the merchant types it again. Losing the field is the cheaper harm.
    var secret by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var summary by remember { mutableStateOf<RestoreSummary?>(null) }
    // The staged result travels with the flag that says whether THIS restore staged a key, so the confirm step never reads a flag from a controller
    // instance that may not be the one that staged.
    var staged by remember { mutableStateOf<BackupController.StagedRestore?>(null) }
    // Saved with the step, because the completion screen's outcome is these lines: a recreation must not turn "the cash book was not
    // applied" into a plain success.
    var cashApplied by progress.cashAppliedState
    var askDiscard by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            // A provider that refuses the read - a revoked permission, a cloud file that will not open - is the phone, not the file: calling
            // that "corrupt" sends the merchant to look for another backup when the one he has is fine.
            var unreadable = false
            val b = withContext(Dispatchers.IO) {
                try { ctx.contentResolver.openInputStream(uri)?.use { BoundedRead.readUpTo(it) } }
                catch (e: java.io.IOException) { unreadable = true; null }
                catch (e: SecurityException) { unreadable = true; null }
                catch (e: Exception) { null } // too big = not a backup (no out-of-memory crash)
            }
            onMain("restorePicked") {
                if (b == null) err = if (unreadable) S.errRestoreFileUnreadable else S.errCorrupt else { bytes = b; err = null; step = RStep.SECRET }
            }
        }
    }

    fun run(discardWaiting: Boolean = false, controller: BackupController = ctl) {
        step = RStep.WORKING
        val sec = if (useKey) Secret.Recovery(secret) else Secret.Password(secret.toCharArray())
        val bytesLocal = bytes
        scope.launch {
            // A fresh install (no mode at all) restoring a personal file: prove the file with no side effects, then make the personal mode and
            // make it active, and only then stage. Any other install is returned unchanged and the ordinary mode check decides. When the mode
            // changed, run() starts again with a controller for it; the second pass finds a mode and goes straight to the ordinary path.
            val prepared: Result<Mode> = runCatching { withContext(Dispatchers.IO) { FreshInstallRestore.prepare(app, bytesLocal!!, sec) } }
            prepared.exceptionOrNull()?.let { e ->
                onMain("restorePrepare") { err = if (e is WrongSecretException) S.errWrongSecret else S.errCheckFailed; step = RStep.SECRET }
                return@launch
            }
            // The controller is passed EXPLICITLY, never read back from the remembered state: `ctl` above is the value captured when this lambda was
            // created, so recursing after setting ctlMode would stage with the OLD mode's controller and fail a personal file as a wrong mode.
            val target = prepared.getOrThrow()
            if (target != ctlMode) { ctlMode = target; run(discardWaiting, BackupController(app, target)); return@launch }
            val outcome = attempt { withContext(Dispatchers.IO) { controller.stage(bytesLocal!!, sec, recovery, discardWaiting) } }
            onMain("restoreStage") {
                outcome.onSuccess { staged = it; summary = it.summary; step = RStep.CONFIRM }
                    .onFailure { e ->
                        if (e is app.qayyid.data.CashbookStillWaitingException) {
                            // Nothing was touched. The merchant decides: continue and lose the waiting cashbook, or stay as he was.
                            err = null; askDiscard = true; step = RStep.SECRET
                        } else {
                            err = restoreFailureMessage(e)
                            // A refused restore used to leave no trace anywhere: the screen said one sentence and the diagnostics got nothing.
                            // The line carries the kind, the class and the stable code - never the reason text, which can name a row - and it goes
                            // to the ring of the book this restore is for.
                            // Imported at the top of the file: written as app.qayyid.data.WriteFailure it resolved against this
                            // screen's own `app` parameter (a QayyidApp), which is how the qualified form failed to compile in
                            // run 49347500891 ("Unresolved reference 'qayyid'").
                            recordRestoreRefusal(app, ctlMode, e)
                            step = RStep.SECRET
                        }
                    }
            }
        }
    }

    if (askDiscard) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { askDiscard = false },
            title = { Text(S.restoreWaitingTitle) },
            text = { Text(S.restoreWaitingBody, modifier = Modifier.testTag("restore_waiting_body")) },
            confirmButton = { androidx.compose.material3.TextButton({ askDiscard = false; run(discardWaiting = true) }, modifier = Modifier.testTag("restore_waiting_continue")) { Text(S.restoreWaitingContinue) } },
            dismissButton = { androidx.compose.material3.TextButton({ askDiscard = false }, modifier = Modifier.testTag("restore_waiting_cancel")) { Text(S.restoreWaitingCancel) } },
        )
    }

    fun backFromRestore() {
        when (step) {
            RStep.DONE -> onRestored()
            RStep.WORKING -> {}
            else -> {
                scope.launch { withContext(Dispatchers.IO) { ctl.discardStaged() } }
                onBack()
            }
        }
    }
    androidx.activity.compose.BackHandler { backFromRestore() }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.restoreTitle, if (step == RStep.WORKING) null else ::backFromRestore)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (step) {
                RStep.PICK -> {
                    Text(S.restoreIntro, color = t.textSecondary)
                    err?.let { Text(it, color = t.rust, modifier = Modifier.testTag("error")) }
                    BigButton(S.chooseFile, "choose_file") { picker.launch(arrayOf("*/*")) }
                }
                RStep.SECRET -> {
                    OutlinedTextField(secret, { secret = it; err = null }, singleLine = true, shape = RoundedCornerShape(14.dp),
                        label = { Text(if (useKey) S.recoveryKeyTitle else S.password) },
                        visualTransformation = if (useKey) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("rs_secret"))
                    SoftButton(if (useKey) S.usePassword else S.useRecovery, "toggle_key", Modifier.fillMaxWidth()) { useKey = !useKey; secret = ""; err = null }
                    err?.let { Text(it, color = t.rust, modifier = Modifier.testTag("error")) }
                    BigButton(S.restoreNow, "rs_go", enabled = secret.isNotEmpty()) { run() }
                }
                RStep.WORKING -> Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { Text(S.working, color = t.text, fontSize = 18.sp) }
                RStep.CONFIRM -> RestoreConfirmBody(summary!!, hasData, hasBox = app.mode() == Mode.BUSINESS && app.prefs.boxId != null,
                    // Fail closed: a readability check that throws is "cannot be read", so the line below the counts is shown and the commit
                    // refuses to clear the file. It read getOrDefault(false), which turned a throw into "readable" and let the restore
                    // write an empty budgets file over the merchant's only copy (deep check, 22 Dec 2026).
                    budgetsUnreadable = runCatching { ctl.currentBudgetsUnreadable() }.getOrDefault(true), onCommit = {
                    step = RStep.WORKING
                    scope.launch {
                        val createdAt = summary!!.createdAt
                        // An Error from commit is not turned into a message: commit closes the database and swaps files, so a
                        // crash there is recovered by DatabaseSwap on the next start, and a message would hide it.
                        val outcome = attempt { withContext(Dispatchers.IO) { ctl.commit(staged!!, createdAt) } }
                        onMain("restoreCommit") {
                            outcome.onSuccess { cashOk ->
                                // A fresh-install restore made the personal mode in prepare(); it becomes the ACTIVE mode only now, after
                                // the restore that fills it succeeded.
                                if (!hadAnyModeAtStart) app.writeModePref(ctlMode)
                                cashApplied = cashOk; step = RStep.DONE
                            }
                                .onFailure { e ->
                                    err = restoreCommitFailureMessage(e, !hadAnyModeAtStart)
                                    // The ring is the mode this restore went into, not whatever is active: a fresh-install restore fills the
                                    // personal book, and its failure is not the business book's.
                                    app.prefsOf(ctlMode).recordWriteFailure(e)
                                    step = RStep.PICK
                                }
                        }
                    }
                })
                RStep.DONE -> {
                    CheckDisc(t.teal)
                    val lines = restoreDoneLines(cashApplied, budgetsCleared = budgetsClearedByRestore(summary), budgetsRefusedUnreadable = ctl.lastBudgetsRefusedUnreadable,
                        budgetsClearRefusedUnreadable = ctl.lastBudgetsClearRefusedUnreadable, budgetsNotWritten = ctl.lastBudgetsNotWritten)
                    Text(lines.first(), color = t.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("restored_done"))
                    lines.drop(1).forEachIndexed { i, l -> Text(l, color = t.rust, fontSize = 15.sp, modifier = Modifier.testTag("restored_note_$i")) }
                    BigButton(S.done, "rs_done", onClick = onRestored)
                }
            }
        }
    }
}
