package app.qayyid

import app.qayyid.data.BUDGET_SAVED
import app.qayyid.data.budgetWrite
import app.qayyid.data.PinTrace
import app.qayyid.data.WriteTrace
import app.qayyid.data.WriteFailure
import app.qayyid.data.StartupTasks
import app.qayyid.ui.importOutcomeText
import app.qayyid.ui.onMain
import app.qayyid.data.SharedBoxController
import app.qayyid.data.PrefsBoxIdentity
import app.qayyid.data.BiometricUnlock
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import app.qayyid.data.CashAudit
import app.qayyid.data.CashKind
import app.qayyid.data.LocalClock
import app.qayyid.data.Mode
import app.qayyid.data.Snapshot
import app.qayyid.data.Store
import app.qayyid.domain.Result
import app.qayyid.export.StatementCsv
import app.qayyid.domain.Side
import app.qayyid.database.DbKeyProblem
import app.qayyid.database.LedgerRepository
import app.qayyid.ui.SharedBoxScreen
import app.qayyid.ui.AddCashEntryScreen
import app.qayyid.ui.ArchivedPartiesScreen
import app.qayyid.data.BackupController
import app.qayyid.data.CashbookAggregator
import app.qayyid.domain.Currencies
import app.qayyid.data.CashbookSnapshot
import kotlinx.coroutines.sync.withLock
import app.qayyid.data.CashbookUnreadableException
import app.qayyid.ui.CashbookScreen
import app.qayyid.ui.CashbookUnreadableScreen
import app.qayyid.ui.unreadableView
import app.qayyid.ui.KeyRecoveryScreen
import app.qayyid.ui.LicenseScreen
import app.qayyid.data.Reminders
import app.qayyid.data.ScheduledBackup
import app.qayyid.domain.LedgerError
import app.qayyid.ui.RatesScreen
import app.qayyid.ui.TopBar
import app.qayyid.ui.QayyidDialog
import app.qayyid.ui.BookMissingScreen
import app.qayyid.ui.ModeChip
import app.qayyid.ui.LocalModeChip
import app.qayyid.ui.AddEntryScreen
import app.qayyid.ui.BackupScreen
import app.qayyid.ui.RestoreScreen
import app.qayyid.ui.BackupBanner
import app.qayyid.ui.shouldShowBackupPrompt
import app.qayyid.ui.LockScreen
import app.qayyid.ui.SecurityScreen
import app.qayyid.ui.AboutScreen
import app.qayyid.ui.CurrenciesScreen
import app.qayyid.ui.EditLogScreen
import app.qayyid.ui.BudgetsScreen
import app.qayyid.data.BudgetAlerts
import app.qayyid.data.BudgetBook
import app.qayyid.data.BudgetWarningMemory
import app.qayyid.data.BudgetStore
import app.qayyid.database.AndroidKeyWrapper
import app.qayyid.domain.Budgets
import app.qayyid.ui.LocalOnOpenSettings
import app.qayyid.ui.SettingsScreen
import app.qayyid.ui.AddPartyScreen
import app.qayyid.ui.EntryDetailsScreen
import app.qayyid.ui.PaymentAllocationScreen
import app.qayyid.ui.LocalTokens
import app.qayyid.ui.MainScaffold
import app.qayyid.ui.NewTxScreen
import app.qayyid.ui.SearchScreen
import app.qayyid.ui.NewTxTypeScreen
import app.qayyid.ui.ModeChoiceScreen
import app.qayyid.ui.PartyProfileScreen
import app.qayyid.ui.ProfileScreen
import app.qayyid.ui.QayyidTheme
import app.qayyid.ui.WelcomeScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A restore staged or in flight in EITHER mode refuses a mode switch: the staged result belongs to the mode that staged it. */
private fun restoreInFlightRefusal(app: QayyidApp): String? =
    Mode.values().firstOrNull { m ->
        val dir = app.getDatabasePath(m.slot.db).parentFile
        dir != null && m.slot.restoreStagedOrInFlight(dir)
    }?.let { S.modeSwitchRefusedRestore }

sealed interface Route {
    data object Welcome : Route
    data object ModeChoice : Route
    data object Profile : Route
    data object Main : Route
    data class Restore(val hasData: Boolean) : Route
    data object Backup : Route
    data object Security : Route
    data object About : Route
    data object Settings : Route
    /** The type chooser in front of the form: the owner asked for the type first (11 Dec 2026). */
    data object NewTxType : Route
    /** [side] is the side the chooser settled, or null when the picker is opened without one. */
    data class NewTx(val side: Side? = null) : Route
    data object Rates : Route
    data object EditLog : Route
    /** The archived parties of both books: the visible route back for a party no list shows. */
    data object Archived : Route
    data object Budgets : Route
    data object SharedBox : Route
    data object Currencies : Route
    data class AddParty(val side: Side, val prefillPhone: String? = null, val prefillName: String? = null, val thenEntry: Boolean = false) : Route
    data class Party(val id: String, val side: Side) : Route
    data class AddEntry(val debt: Boolean, val partyId: String?, val side: Side) : Route
    data class Details(val entryId: String) : Route
    data class Allocate(val paymentId: String) : Route
    data class License(val note: String? = null) : Route
    data object Cashbook : Route
    data class AddCash(val kind: CashKind, val initialCategory: String? = null, val initialCurrency: String? = null) : Route
    /**
     * The search destination. The business bar carries it as a tab; the personal bar does not, so the personal book reaches the same
     * screen from «المزيد» - one destination, one result list, both books.
     */
    data object Search : Route
}

// FragmentActivity (still a ComponentActivity) is what BiometricPrompt needs.
class MainActivity : FragmentActivity() {
    private var stoppedAt = 0L
    private val lockRequested = mutableStateOf(false)
    private val themeMode = mutableStateOf("system")
    // A file opened from a chat or a file manager: read in onCreate for a cold start, in onNewIntent when the app is already up.
    private val boxIncoming = mutableStateOf<BoxFile?>(null)
    private var boxSeq = 0L

    private fun applySecure() {
        if ((application as QayyidApp).prefs.secureScreen) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as QayyidApp
        themeMode.value = app.prefs.theme
        applySecure()
        boxIncoming.value = takeBoxFile(intent)
        // Same look on every Android version: content under the bars, bars transparent (Android 15+ does this anyway, and Android 16 no longer allows opting out).
        enableEdgeToEdge()
        setContent {
            val dark = when (themeMode.value) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
            var topBarShown by remember { mutableStateOf(true) }
            var bottomBarShown by remember { mutableStateOf(true) }
            // The in-app theme can differ from the phone's theme: bar icons must follow the app's bar chrome, not the phone's theme.
            val view = androidx.compose.ui.platform.LocalView.current
            androidx.compose.runtime.SideEffect {
                val c = androidx.core.view.WindowCompat.getInsetsController(window, view)
                c.isAppearanceLightStatusBars = !dark && !topBarShown
                c.isAppearanceLightNavigationBars = !dark && !bottomBarShown
            }
            QayyidTheme(dark) {
                val t = LocalTokens.current
                // Background first, then system-bar strips matching the top & bottom bars, then padded content so edge-to-edge bars blend seamlessly.
                Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(t.bg, t.bgEnd)))) {
                    if (topBarShown) {
                        Box(
                            Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars)
                                .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(t.bar, t.barEnd)))
                                .align(Alignment.TopCenter),
                        )
                    }
                    if (bottomBarShown) {
                        Box(
                            Modifier.fillMaxWidth().windowInsetsBottomHeight(WindowInsets.navigationBars)
                                .background(t.navBg)
                                .align(Alignment.BottomCenter),
                        )
                    }
                    Box(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                        QayyidRoot(
                            app,
                            lockRequested,
                            themeMode.value,
                            { themeMode.value = it; app.prefs.theme = it },
                            ::applySecure,
                            boxIncoming = boxIncoming.value,
                            onBoxHandled = { f -> if (boxIncoming.value === f) boxIncoming.value = null },
                            onBarsChanged = { hasTop, hasBottom ->
                                topBarShown = hasTop
                                bottomBarShown = hasBottom
                            },
                        )
                    }
                }
            }
        }
    }

    /**
     * A second file opened while the app is running does not come back through onCreate: the system delivers it here, on
     * top of the book that is already open, so it is applied without restarting anything the merchant is doing.
     */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeBoxFile(intent)?.let { boxIncoming.value = it }
    }

    /**
     * The one file this intent carries, if it is one of ours, taken off the intent as it is read: the activity keeps its
     * intent across a rotation, and a rotation must not apply the same file a second time.
     */
    private fun takeBoxFile(intent: android.content.Intent?): BoxFile? {
        val uri = boxFileUri(intent) ?: return null
        if (intent != null) {
            intent.data = null
            intent.removeExtra(android.content.Intent.EXTRA_STREAM)
        }
        boxSeq += 1
        return BoxFile(uri, boxSeq)
    }

    // A stop/start caused by the system fingerprint prompt is not the user leaving the app: it must not re-lock right after a good finger.
    override fun onStop() { super.onStop(); PinTrace.log("activity stopped: state=" + lifecycle.currentState + " biometric prompt active=" + BiometricUnlock.active); if (!BiometricUnlock.active) stoppedAt = SystemClock.elapsedRealtime() }

    override fun onStart() {
        super.onStart()
        val app = application as QayyidApp
        if (BiometricUnlock.active) { PinTrace.log("activity started: state=" + lifecycle.currentState + " biometric prompt active, no lock decision"); return }
        val relock = stoppedAt > 0 && app.pin.hasPin && SystemClock.elapsedRealtime() - stoppedAt >= app.prefs.autoLockSeconds * 1000L
        PinTrace.log("activity started: state=" + lifecycle.currentState + " away=" + (if (stoppedAt > 0) (SystemClock.elapsedRealtime() - stoppedAt).toString() + "ms" else "none") + " limit=" + app.prefs.autoLockSeconds + "s lock requested=" + relock)
        if (relock) lockRequested.value = true
        stoppedAt = 0L
    }
}

@Composable
fun QayyidRoot(
    app: QayyidApp,
    lockRequested: androidx.compose.runtime.MutableState<Boolean>,
    theme: String,
    onTheme: (String) -> Unit,
    onSecureChange: () -> Unit,
    boxIncoming: BoxFile? = null,
    onBoxHandled: (BoxFile) -> Unit = {},
    onBarsChanged: (Boolean, Boolean) -> Unit = { _, _ -> },
) {
    val scope = rememberCoroutineScope()
    var store by remember { mutableStateOf<Store?>(null) }
    var snap by remember { mutableStateOf<Snapshot?>(null) }
    // A fresh install has no book at all. Nothing at launch may make one: the first screen asks which book this phone starts
    // with, and the pick is what makes it. Creating the business book here is what used to make hasAnyMode() true before the
    // choice, so a personal backup offered on that first screen could never be restored into the personal book.
    var freshInstall by remember { mutableStateOf(!app.hasAnyMode()) }
    // The active book's empty state, not the business one: a personal screen must never offer the business category lists.
    var cashSnap by remember { mutableStateOf(CashbookSnapshot.emptyFor(app.mode())) }
    // A box file opened from a chat or a file manager: applied once the book is open, and what it did is shown.
    var boxImport by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    // The first outcome of each incoming box file that applied, by BoxFile.seq: see the box-import effect below. Declared above the
    // lock screen's early return, so it survives a re-lock; written from the IO hop, hence the concurrent map.
    val firstBoxRun = remember { java.util.concurrent.ConcurrentHashMap<Long, LedgerRepository.ImportOutcome>() }
    // An unreadable cashbook is an error state, never an empty one: nothing is shown as zero and nothing is written until the owner decides.
    var cashError by remember { mutableStateOf<CashbookUnreadableException?>(null) }
    // One cashbook change at a time, so a slow earlier result can never overwrite a newer one on screen.
    val cashLock = remember { kotlinx.coroutines.sync.Mutex() }
    fun cashRun(op: () -> CashbookSnapshot, after: () -> Unit = {}, onFail: () -> Unit = {}, label: String = "") {
        scope.launch {
            cashLock.withLock {
                WriteTrace.log("cashRun[" + label + "] work starts")
                // Everything after the IO hop is written on the main thread explicitly: the cashbook snapshot, the error and the
                // screen's own follow-up. A continuation that comes back on a worker leaves the composition waiting for an event
                // that never comes, and the screen keeps the old state until something else happens to ask for a frame.
                try {
                    val fresh = withContext(Dispatchers.IO) { op() }
                    WriteTrace.log("cashRun[" + label + "] resumed after the IO hop")
                    withContext(Dispatchers.Main.immediate) {
                        WriteTrace.log("cashRun[" + label + "] state written and after() runs")
                        cashSnap = fresh; cashError = null; after()
                    }
                }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: CashbookUnreadableException) {
                    withContext(Dispatchers.Main.immediate) {
                        // The screen is being replaced by the unreadable-book screen, but its guard must not sit there
                        // waiting for its two-second reset: the write did not land, so the screen hears it now.
                        onFail()
                        cashError = e
                    }
                }
                // Any other failure (disk full, a refused value): the screen keeps what it had, the app does not close, the user is told.
                // The failure is recorded and told apart like every other write: a full phone and a refused value get their own lines.
                catch (e: Exception) {
                    val line = WriteFailure.report(e) { app.prefs.recordWriteFailure(it) }
                    withContext(Dispatchers.Main.immediate) {
                        // The screen that asked for the write hears that it did not land, so it keeps the merchant's draft.
                        onFail()
                        android.widget.Toast.makeText(app, line, android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }
    // How the cashbook is opened: at start, and again after a restore, so the screen never keeps the snapshot of the book that was replaced.
    val openCashbook: () -> CashbookSnapshot = {
        if (!BackupController(app, app.mode()).applyPendingCashbook()) throw CashbookUnreadableException("restored cashbook could not be applied yet", false, null, afterRestore = true)
        val opened = app.cashbook.snapshot()
        // The file was missing and the last saved copy was opened: say so once, in one plain line, with the day that copy is
        // from. The day is read before the notice is taken, because taking it is what clears the pair.
        val copyDay = app.cashbook.recoveredCopyDay
        if (app.cashbook.takeRecoveryNotice()) android.os.Handler(android.os.Looper.getMainLooper()).post {
            val line = if (copyDay != null) S.cashRecoveredFromCopy + " · " + StatementCsv.dateText(copyDay) else S.cashRecoveredFromCopy
            android.widget.Toast.makeText(app, line, android.widget.Toast.LENGTH_LONG).show()
        }
        // The same one-line treatment for a restore that was discarded or put back: the merchant is told what happened to his book.
        app.takeRestoreNotice()?.let { line -> android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(app, line, android.widget.Toast.LENGTH_LONG).show()
        } }
        opened
    }
    var cashbookEnabled by remember { mutableStateOf(app.prefs.cashbookEnabled) }
    // A refused currency change is shown with the number it is about; the write path decides, this only reports it.
    var currencyRefusal by remember { mutableStateOf<app.qayyid.domain.LedgerError?>(null) }
    var failed by remember { mutableStateOf(false) }
    var keyProblem by remember { mutableStateOf<DbKeyProblem?>(null) }
    // The mode the key problem belongs to, captured at detection. The recovery screen acts on THIS mode, so a switch in between cannot
    // set aside the other book.
    var keyProblemMode by remember { mutableStateOf(Mode.BUSINESS) }
    // The one sentence that refuses a switch while a restore is staged or in flight; null means the switch is allowed.
    var switchRefusal by remember { mutableStateOf<String?>(null) }
    // One switch at a time, and only the newest attempt writes the screen: see switchMode.
    // COVERAGE GAP: these two are reviewed, not tested. A test of the overlap would need a second tap that lands while the first switch is
    // still running, and the only level that can hold a switch mid-flight is the device UI, where a timing test would be flaky and would
    // prove less than it costs. What is covered: one tap makes and opens a book, a create that fails changes nothing and can be retried
    // (androidTest), and the create take-back itself (JVM, ModeCreateAtomicTest).
    var switchInFlight by remember { mutableStateOf(false) }
    var switchAttempt by remember { mutableStateOf(0) }
    // A switch into a book that was here and is gone asks first: a fresh empty book in its place is not a first creation.
    var pendingCreate by remember { mutableStateOf<PendingCreate?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var tab by rememberSaveable { mutableStateOf(0) }
    val stack = remember { mutableStateListOf<Route>() }
    fun push(r: Route) { stack.add(r) }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

    /**
     * The pick on a fresh install. The book is made here, by the merchant's own choice, and never at launch: createMode is the
     * one place a book is made, and this is its first-run caller. The book is opened and its snapshot read before anything
     * moves, and the pref is written last, so a create that fails leaves the choice on screen with nothing made.
     */
    fun startFreshBook(target: Mode) {
        scope.launch {
            try {
                val made = withContext(Dispatchers.IO) { app.createMode(target) }
                val madeSnap = withContext(Dispatchers.IO) { made.snapshot() }
                onMain("freshBookMade") {
                    app.writeModePref(target)
                    store = made; snap = madeSnap; freshInstall = false
                    cashSnap = CashbookSnapshot.emptyFor(target); cashError = null
                    // The name screen follows, the same one a switch lands on: a book is never opened unnamed.
                    stack.clear(); stack.add(Route.Profile)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                app.prefs.recordWriteFailure(e)
                onMain("freshBookFailed") { android.widget.Toast.makeText(app, S.errDbOpen, android.widget.Toast.LENGTH_LONG).show() }
            }
        }
    }

    /**
     * A restore has committed: the restored book, the stack it belongs to and the cashbook cleared, then the cashbook opened.
     * One function because a fresh install reaches the same screen before any book exists, and two copies of this block would
     * drift into two different orders.
     */
    fun applyRestore() {
        scope.launch {
            try {
                val ns = withContext(Dispatchers.IO) { app.store() }
                val fresh = withContext(Dispatchers.IO) { ns.snapshot() }
                // One block, in this order: the restored book, the screen stack it belongs to, and the cashbook cleared.
                // Split it and a frame can show the restored ledger beside the replaced cashbook's numbers, which is the
                // one thing this path must never draw.
                onMain("restoreApplied") {
                    store = ns; snap = fresh; freshInstall = false; tab = 0; stack.clear(); stack.add(Route.Main)
                    // The warnings a replaced book had already spoken are not about the restored rows: forget them, so the restored book
                    // warns about its own spending instead of staying silent (17 Dec 2026).
                    runCatching { BudgetWarningMemory(app, app.mode()).clear() }
                    // A restore replaces the cashbook too. The old snapshot is cleared first, so no screen can show the replaced book's numbers
                    // beside the restored ledger, and a cashbook that cannot be opened is an error state, never the old numbers.
                    cashSnap = CashbookSnapshot.emptyFor(app.mode()); cashError = null
                }
                cashLock.withLock {
                    try {
                        val opened = withContext(Dispatchers.IO) { openCashbook() }
                        onMain("restoreCashbook") { cashSnap = opened; cashError = null }
                    }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: CashbookUnreadableException) { onMain("restoreCashbookFailed") { cashError = e } }
                    catch (e: Exception) { onMain("restoreCashbookFailed") { cashError = CashbookUnreadableException(e.message ?: e.javaClass.simpleName, false, e, afterRestore = true, openFailedAfterRestore = true) } }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val failedBook = (e as? QayyidApp.ModeOpenFailedException)?.mode ?: app.mode()
                val cause = (e as? QayyidApp.ModeOpenFailedException)?.cause ?: e
                onMain("restoreFailed") { keyProblemMode = failedBook; keyProblem = DbKeyProblem.classify(cause); failed = true }
            }
        }
    }

    // The stack as text, kept by the saved state so a phone that kills the app in the background brings the merchant back
    // where he was instead of the home screen. Whether those screens still make sense is decided after the book loads.
    var stackText by rememberSaveable { mutableStateOf("") }
    var stackRestored by remember { mutableStateOf(false) }
    // Nothing is encoded until the startup restore has read the saved text. On the first frame of a restored composition the
    // stack is still empty, and encoding it there writes "" over the text the saved state just handed back: the restore then
    // decodes nothing, keeps nothing, and the merchant lands on home with the form he was filling in gone. Once the restore
    // has run, the stack it puts back is itself a change, so the first real write happens then.
    LaunchedEffect(stack.toList()) { if (stackRestored) stackText = RouteCodec.encode(stack.toList()) }
    var lockedAtStart by remember { mutableStateOf(app.pin.hasPin) }
    /**
     * The mode switch. The order is the ruling: the target mode is OPENED first, and MADE first when it is not on the phone yet (a switch
     * is the owner's explicit action and the only place a book is ever made), so a database or key that will not open refuses the switch in
     * place and leaves the current book exactly as it is; then the in-memory state and the pref move in ONE block on the main thread, the
     * pref written last, so no frame can draw one book's numbers under the other book's categories; the old mode is closed only after that. A restore staged or in flight in either mode refuses the switch outright: the staged result is
     * bound to the mode that staged it and a restore finishes in the mode it started in, so it is neither discarded nor carried across.
     */
    fun switchMode(target: Mode, landOn: Route = Route.Main, toastOnRefusal: Boolean = false, confirmedCreate: Boolean = false) {
        // One switch at a time: a tap that lands while a switch is running is ignored, because the book it would open is the book already
        // being opened. `mine` is the attempt token, and only the newest attempt writes the screen, so a late finisher can never put an old
        // refusal over a book that was just opened.
        if (switchInFlight) return
        if (target == app.mode()) return
        val refusal = restoreInFlightRefusal(app)
        if (refusal != null) { switchRefusal = refusal; return }
        switchRefusal = null
        switchInFlight = true
        val mine = ++switchAttempt
        val old = app.mode()
        // Debug-build trace only (WriteTrace is a no-op outside a debuggable build): a switch that refuses leaves no other line behind, and
        // "the switch did nothing" is otherwise indistinguishable from "the tap never reached it".
        WriteTrace.log("switchMode[" + target.key + "] start from " + old.key + " attempt=" + mine + " made=" + !app.modeExists(target))
        scope.launch {
            try {
                // The gone-book case below has to stop the switch from inside a withContext block, where a return is
                // prohibited (it is not inline). It records the answer it put on screen in this flag instead, and the
                // launch body returns on it before the refusal branch, so the refusal is never overwritten.
                var deferred = false
                val opened = runCatching {
                    withContext(Dispatchers.IO) {
                        // A switch is the owner's explicit action, so a target that is not on the phone yet is MADE here, and createMode is the
                        // only place a mode is ever made: a background run still cannot make one. A target that is already there is only opened
                        // and never taken back, so a failed open can never delete a book that exists. The store createMode returns is the one
                        // store(target) hands back, so the snapshot below and the cashbook read the new book's own database with its own key. A
                        // create that fails throws out of here, so the refusal carries its real message and nothing has moved.
                        // A book that was here and is gone is not a first creation: making a fresh empty one without a word is
                        // how a merchant ends up recording into a replacement that looks like his own book. The cashbook rows that
                        // outlived the ledger are counted too, because those are what make the empty book look real.
                        if (!app.modeExists(target) && app.modeSeen(target) && !confirmedCreate) {
                            WriteTrace.log("switchMode[" + target.key + "] book gone: asking")
                            // The result, not a defaulted zero: a cashbook that will not open used to read as "no rows", and the app then
                            // offered to make a fresh empty book over a cashbook that may hold every cash entry the merchant has
                            // (deep check, 22 Dec 2026). Fail closed: an unreadable cashbook refuses the create and says which file.
                            val rowsRead = runCatching { app.cashbookOf(target).snapshot().entries.size }
                            withContext(Dispatchers.Main.immediate) {
                                if (mine != switchAttempt) return@withContext
                                val book = if (target == Mode.PERSONAL) S.modePersonal else S.modeBusiness
                                // A cashbook that outlived its ledger is a book that is incomplete, not a book to replace: a
                                // fresh empty ledger beside those rows is exactly what would look like the merchant's own book.
                                // So that case is refused outright, with the rows named, and nothing is created.
                                val rows = rowsRead.getOrNull()
                                if (rowsRead.isFailure) switchRefusal = S.modeCashbookUnreadableLine(book)
                                else if (rows != null && rows > 0) switchRefusal = S.modeMissingLine(book) + " " + S.modeCashbookLeftBehind(book, rows)
                                else pendingCreate = PendingCreate(target, rows ?: 0)
                            }
                            deferred = true
                            null
                        } else {
                        if (!app.modeExists(target)) { WriteTrace.log("switchMode[" + target.key + "] createMode"); app.createMode(target); WriteTrace.log("switchMode[" + target.key + "] createMode returned") }
                        val fresh = app.store(target, create = false)
                        Triple(fresh, fresh.snapshot(), runCatching { app.cashbookOf(target).snapshot() })
                        }
                    }
                }
                val opened3 = opened.getOrNull()
                if (opened3 == null) {
                    if (deferred) return@launch
                    // Nothing has moved and the current book keeps working. The owner is on Home, so the sentence is shown under the switch
                    // chip there and they stay where they are: sending them to a recovery screen for a book they merely tried to open would
                    // invite acting on the wrong book's key screen. The line is recorded against the target mode so a refusal leaves a trace
                    // for support.
                    val e = opened.exceptionOrNull()
                WriteTrace.log("switchMode[" + target.key + "] refused: " + ((e as? QayyidApp.ModeOpenFailedException)?.cause ?: e).let { it?.message ?: it?.javaClass?.simpleName ?: "no cause" })
                    // Only the newest attempt speaks here. The check sits on the launch body itself, where a return is allowed: a
                    // return out of a withContext block is prohibited (it is not inline).
                    if (mine != switchAttempt) return@launch
                    withContext(Dispatchers.Main.immediate) {
                        switchRefusal = S.modeSwitchFailed(if (target == Mode.BUSINESS) S.modeBusiness else S.modePersonal)
                        // First run has no chip to show that sentence under (the chip is off Welcome, ModeChoice and Profile), so the same
                        // line is shown as a toast there instead of vanishing.
                        if (toastOnRefusal) android.widget.Toast.makeText(app, switchRefusal, android.widget.Toast.LENGTH_LONG).show()
                        // A refusal for a book that EXISTS is filed in that book's own ring. A refusal for a book that was never made is
                        // filed in the book the merchant is in, because nothing may be written under a mode that has no book: a line
                        // there reads as "this book was here" to modeSeen, and the next tap then raises the disappeared-book confirmation
                        // for a book that never existed (run 49316089331).
                        if (e != null) (if (app.modeExists(target)) app.prefsOf(target) else app.prefsOf(old)).recordStartupFailure(
                            WriteFailure.startupLine("switch to " + target.key + " refused", (e as? QayyidApp.ModeOpenFailedException)?.cause ?: e)
                        )
                    }
                    return@launch
                }
                // Guarded like the refusal, although the single-flight flag already makes it unreachable today: if the flag is ever relaxed,
                // a late finisher must not move the screen onto a book a newer attempt replaced.
                if (mine != switchAttempt) return@launch
                withContext(Dispatchers.Main.immediate) {
                    // ONE block: store, snap and cashSnap together, then the pref last. Nothing suspends between these writes.
                    store = opened3.first
                    snap = opened3.second
                    cashSnap = opened3.third.getOrNull() ?: CashbookSnapshot.emptyFor(target)
                    cashError = opened3.third.exceptionOrNull()?.let { e -> e as? CashbookUnreadableException ?: CashbookUnreadableException(e.message ?: e.javaClass.simpleName, false, e) }
                    cashbookEnabled = app.prefsOf(target).cashbookEnabled
                    stack.clear(); stack.add(landOn); tab = 0
                    app.writeModePref(target)
                WriteTrace.log("switchMode[" + target.key + "] open and pref written, attempt=" + mine)
                    // No re-lock on a switch: the owner's decision (Hameed, "مفتوح"), which reverses the default that a book
                    // change re-prompts. The PIN is install-level, so it was never a second secret; the session carries across the switch, and
                    // the automatic re-lock after the idle timeout is unchanged.
                }
                app.closeForSwap(old)
                // The alarm is one install-level alarm, and both modes now default to reminders ON, so a book that was just opened must get its
                // schedule now instead of at the next launch: otherwise the owner's switch says on with nothing behind it until they reopen the
                // app. A failure here cannot undo a switch that already succeeded, so it is recorded the way the startup one is.
                app.prefsOf(target).remindersScheduleFailed = !StartupTasks.attempt("reminders after switch", { line -> app.prefsOf(target).recordStartupFailure(line) }) { Reminders.schedule(app) }
            } finally { if (mine == switchAttempt) switchInFlight = false }
        }
    }
    // On every composition: which of the two reasons is holding the lock. A write that never reaches this line means the
    // composition never ran (the frame clock), and a line here with lockRequested true after an unlock is a real re-lock.
    PinTrace.log("lock decision: lockedAtStart=" + lockedAtStart + " lockRequested=" + lockRequested.value)
    if (lockedAtStart || lockRequested.value) {
        LaunchedEffect(Unit) { onBarsChanged(false, false) }
        LockScreen(app) {
            lockedAtStart = false
            lockRequested.value = false
            // The line that tells a red run apart: the app decided to unlock here and the screen did not follow (no "lock
            // screen disposed" after this line), or it never decided at all (no line here). Debug builds only.
            PinTrace.log("unlock state written: lockedAtStart=" + lockedAtStart + " lockRequested=" + lockRequested.value)
        }
        return
    }

    LaunchedEffect(attempt) {
        // Nothing to finish on a fresh install: there is no book, and opening a cashbook for one would be opening a book.
        if (freshInstall) return@LaunchedEffect
        // A restore that was committed but whose cashbook was not applied yet (app killed in between) is finished here, off the UI thread.
        // A pending cashbook this phone cannot open is kept and no longer retried; the merchant is told once, and the cashbook opens.
        // Every mode that exists, not only the active one: a pending cashbook of the other mode is finished too. A mode with no database is skipped, never created.
        val unreadable = withContext(Dispatchers.IO) {
            // Each mode on its own try: one mode whose cashbook will not open must not skip the other mode, and must not skip
            // the cashbook open that follows. The mode that threw is recorded in its own failure log.
            Mode.values().filter { app.modeExists(it) }.map { m ->
                try { BackupController(app, m).let { it.applyPendingCashbook(); it.takePendingUnreadableNotice() } }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { app.prefsOf(m).recordStartupFailure(WriteFailure.startupLine("pending cashbook " + m.key, e)); false }
            }.any { it }
        }
        onMain("startupCashbook") {
            if (unreadable) android.widget.Toast.makeText(app, S.cashPendingUnreadable, android.widget.Toast.LENGTH_LONG).show()
            cashRun(openCashbook)
        }
    }
    LaunchedEffect(attempt) {
        // A fresh install opens on the choice, with no book behind it: the licence, the alarms and the book itself all wait
        // for the pick. Nothing is lost by waiting, because every one of those is off or absent until a book exists.
        if (freshInstall) {
            // There is no book to resolve a saved screen against, so nothing is restored here. The flag still goes up: it is
            // also what lets the encoder write, and a session that never sets it saves an empty stack, so the next death
            // would land the merchant on the opening screen with no memory of where he was.
            stackRestored = true
            if (stack.isEmpty()) stack.add(Route.Welcome)
            return@LaunchedEffect
        }
        try {
            // A licence or alarm failure must not stop the books from opening, but it is no longer silent: each one is
            // recorded, so a reminder switch that says "on" with nothing behind it can be found later.
            val record: (String) -> Unit = { app.prefs.recordStartupFailure(it) }
            StartupTasks.attempt("license", record) { withContext(Dispatchers.IO) { app.license.refresh() } }
            // The reminder schedule is the one startup task whose failure gets a line of its own: a switch that says on
            // with nothing behind it is the case where silence is the harm. One flag, set here, cleared by the next open.
            app.prefs.remindersScheduleFailed = !StartupTasks.attempt("reminders", record) { Reminders.schedule(app) }
            StartupTasks.attempt("nightly backup", record) { ScheduledBackup.schedule(app) }
            val s = withContext(Dispatchers.IO) { app.store() }
            val sn = withContext(Dispatchers.IO) { s.snapshot() }
            // The book is readable only from here, so everything that depends on it is applied in one main-thread block: the
            // store, the snapshot, the kept screen stack and the opening screen. Split it and a frame can draw the new book
            // beside the old stack, or the opening screen before the book it belongs to.
            onMain("startupLoad") {
                store = s; snap = sn
                // The saved stack is read now, not earlier: a screen is kept only if what it names is still in the book, and
                // the book is only readable here. Before this point the app shows its opening state, never a restored screen.
                if (!stackRestored) {
                    // Read first, then open the gate: the text is the only copy of where the merchant was, and the encoder
                    // is allowed to run the moment the flag is up. Read after it and a frame between the two could replace
                    // this with an empty stack.
                    val saved = stackText
                    stackRestored = true
                    val kept = RouteResolution.keep(
                        RouteCodec.decode(saved),
                        partyExists = { id -> sn.party(id) != null },
                        // Open means not archived: a saved new-entry form for an archived party is dropped, the profile is kept.
                        partyOpen = { id -> sn.party(id)?.archivedAt == null },
                        entryExists = { id -> sn.entries.any { e -> e.id == id } },
                    )
                    if (kept.isNotEmpty()) { stack.clear(); stack.addAll(kept) }
                }
                // The book question, not the name question: `sn.business` is the shop's NAME row, and a book made by a switch (the
                // Personal book) never has one, so asking it sent every Personal cold start to «ابدأ» instead of Home (20 Dec 2026).
                // `freshInstall` is the only state with no book behind it, and it is the only one that belongs on Welcome.
                if (stack.isEmpty()) stack.add(if (freshInstall) Route.Welcome else Route.Main)
            }
            // The budget warning is decided and remembered in domain, and posted so it reaches him without opening the screen. It runs
            // AFTER the first screen, off the launch path, on purpose: to count what is due it opens the budget file, the cashbook and
            // the book, which is three keystore reads, and nothing a person sees on opening depends on it. In front of the snapshot it
            // delayed the launch, and when a leftover budget made every launch take this path it pushed a whole instrumented suite past
            // its time limit. Deferred, it takes as long as it takes and the screen does not wait for it.
            launch(Dispatchers.IO) {
                StartupTasks.attempt("budget warnings", record) { BudgetAlerts.run(app) }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // The failed book comes from the exception itself: by now mode() has fallen back, so asking it would name the wrong book.
            val failedBook = (e as? QayyidApp.ModeOpenFailedException)?.mode ?: app.mode()
            val cause = (e as? QayyidApp.ModeOpenFailedException)?.cause ?: e
            onMain("startupLoadFailed") { keyProblemMode = failedBook; keyProblem = DbKeyProblem.classify(cause); failed = true }
        }
    }

    val s = store
    val sn = snap
    val kp = keyProblem
    if (failed && kp != null) {
        KeyRecoveryScreen(app, keyProblemMode, kp, attempt) { failed = false; keyProblem = null; attempt++ }
        return
    }
    if (failed) { Box(Modifier.fillMaxSize(), Alignment.Center) { Text(S.errDbOpen) }; return }
    // The saved book could not be shown this launch: the app has the business book open so a screen can be drawn, and it says
    // which book is missing before anything can be recorded in it. Pressing the button is the merchant choosing that book, and
    // that choice is what moves the saved pointer; a launch never makes it for him.
    val bookFallback = app.fallback
    var fallbackChosen by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    if (bookFallback != null && !fallbackChosen) {
        BookMissingScreen(bookFallback, onOpenBusiness = {
            fallbackChosen = true
            app.writeModePref(app.mode())
            app.fallback = null
        })
        return
    }
    if (s == null || sn == null || stack.isEmpty()) {
        // A fresh install: no book exists, so only the screens that come before one are drawn, and every other route waits for
        // the pick that makes the book. This is also the only path where a personal backup can be restored into a book that is
        // not there yet, which is why nothing may create one earlier.
        val before = if (freshInstall) stack.lastOrNull() else null
        when {
            before == Route.Welcome -> WelcomeScreen({ push(Route.ModeChoice) }, { push(Route.Restore(false)) })
            before == Route.ModeChoice -> ModeChoiceScreen(onPick = { startFreshBook(it) }, onBack = { pop() })
            before is Route.Restore -> RestoreScreen(app, before.hasData, { pop() }) { applyRestore() }
            else -> Box(Modifier.fillMaxSize(), Alignment.Center) { Text(S.appName) }
        }
        return
    }

    /** The one place a write's message is put on screen, so a site with its own line and a site with the generic one look the same. */
    fun toast(text: String) { android.widget.Toast.makeText(app, text, android.widget.Toast.LENGTH_LONG).show() }
    /**
     * For a write whose screen has no place to show an error: a refused or failed write says the line the ledger gives that
     * refusal, the same one the entry screens show (S.errLine). The failure log already has its line, written by the storage
     * hook, so only the merchant's line is here.
     */
    fun <T> toastIfErr(res: Result<T>) {
        if (res is Result.Err) toast(S.errLine(res.error))
    }
    /**
     * A failure in [work] never crashes the app: the line for that failure is shown and [onFail] lets the screen reset itself (busy flags).
     * Cancellation (the scope ends with the screen) is rethrown, not reported. If the write succeeded but the refresh of the snapshot fails,
     * the write's real result is still delivered (with the last good snapshot), so the user is not told it failed and does not retry a write that happened.
     */
    /**
     * Rewrites every budget line in the open book that names [oldName] as [newName], and says how many budgets moved.
     *
     * A rename that reached the cashbook but not the budgets left a line reading zero spent against a full budgeted amount, which reads as
     * a line he has not touched while his spending moved under a new name (17 Dec 2026). If a budget already has a line under the new name
     * the two are merged - the dialog refuses two lines on one category because that category's rows would be counted twice - and the
     * budgeted amounts are added, so the total he planned does not change.
     */
    /**
     * What a budget rename did: [ok] is false when the budgets could not be written, so the cashbook rename must not go
     * on; [previous] is the list as it was, so it can be put back if the cashbook half fails.
     */
    /**
     * [unreadable] is why a rewrite did nothing when the budgets file is there and could not be read: the caller says that, rather than
     * reporting a rename that never happened (audit, 19 Dec 2026). It never means the file was written.
     */
    class BudgetRewrite(val ok: Boolean, val previous: List<Budgets.Budget>?, val unreadable: Boolean = false)

    /**
     * Rewrites the budget lines that name [oldName] as [newName], and hands back the list it replaced.
     *
     * Only the line being renamed is folded into its new name: the fold used to run over every line of the budget, so a
     * stored budget that already held two lines on one category (restored from a backup, or written before the dialog
     * enforced one line per category) had those two summed by a rename that never touched them. Every other line is left
     * exactly as it was, duplicate pairs included.
     */
    suspend fun rewriteBudgets(oldName: String, newName: String): BudgetRewrite {
        val old = oldName.trim(); val next = newName.trim()
        if (old.isEmpty() || next.isEmpty() || old == next) return BudgetRewrite(true, null)
        val book = BudgetBook.of(app, app.mode())
        // The file is there and cannot be read: nothing was renamed, and saying ok here would tell the merchant a rename happened that
        // never did. Nothing is written either - the budgets are left exactly as they are.
        val current = book.load() ?: return BudgetRewrite(false, null, unreadable = true)
        val (rewritten, moved) = Budgets.renamed(current, old, next)
        if (moved == 0) return BudgetRewrite(true, null)
        val ok = withContext(Dispatchers.IO) { book.save(rewritten) }
        return BudgetRewrite(ok, if (ok) current else null)
    }

    /**
     * The rename is one action across two files, and the budgets go first.
     *
     * What this guarantees: if the budgets cannot be written, the cashbook is not touched; if the cashbook rename fails,
     * the budgets are put back. No FAILED write leaves the pair split.
     *
     * What it does not guarantee: a process death between the two writes. If the app is killed after the budgets moved and
     * before the cashbook did, the pair is split the other way and nothing says so until the next rename or a look at both
     * screens. Closing that needs a pending-rename marker replayed on next open, which is not in this pass; the comment
     * says so rather than claiming a guarantee the code does not make.
     */
    fun renameCategoryEverywhere(kind: CashKind, oldName: String, newName: String) {
        scope.launch {
            val rewrite = if (kind == CashKind.EXPENSE) withContext(Dispatchers.IO) { rewriteBudgets(oldName, newName) } else BudgetRewrite(true, null)
            if (!rewrite.ok) {
                // The reason he is told: an unreadable budgets file is not a failed save, and «تعذّر الحفظ» would be the wrong sentence
                // for a rename that never started.
                withContext(Dispatchers.Main.immediate) { toast(if (rewrite.unreadable) S.budgetsUnreadableRename else S.errGeneric) }
                return@launch
            }
            // The warning memory moves with the category in the same action: a renamed line that kept its old key would announce
            // the same crossing twice (main's sweep, 22 Dec 2026).
            runCatching { BudgetWarningMemory(app, app.mode()).renameCategory(oldName, newName) }
            cashRun({ app.cashbook.renameCategory(kind, oldName, newName) }, onFail = {
                val previous = rewrite.previous
                // The rollback's own result is reported, not swallowed: a failed put-back leaves the budgets on the new name and the cashbox on
            // the old one, which is a split he has to be told about (audit, 19 Dec 2026).
            if (previous != null) scope.launch {
                val putBack = withContext(Dispatchers.IO) { BudgetBook.of(app, app.mode()).save(previous) }
                if (!putBack) withContext(Dispatchers.Main.immediate) { toast(S.renameRollbackFailed) }
            }
            })
        }
    }

    fun <T> io(work: () -> T, onFail: () -> Unit = {}, label: String = "", then: (T, Snapshot) -> Unit) {
        scope.launch {
            WriteTrace.log("io[" + label + "] work starts")
            val written: T = try { withContext(Dispatchers.IO) { work() } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                // A refusal, a storage failure and an unknown one are told apart, and the reason is kept instead of thrown
                // away: the merchant gets the line for what actually happened, and the log keeps the rest.
                app.prefs.recordWriteFailure(e)
                withContext(Dispatchers.Main.immediate) {
                    WriteTrace.log("io[" + label + "] failed: onFail runs")
                    android.widget.Toast.makeText(app, WriteFailure.textOf(e), android.widget.Toast.LENGTH_LONG).show(); onFail()
                }
                return@launch
            }
            WriteTrace.log("io[" + label + "] resumed after the IO hop")
            val fresh: Snapshot? = try { withContext(Dispatchers.IO) { s.snapshot() } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                // A reread that failed leaves the screen showing what it showed before the write, which looks like a save that did nothing.
                // The screen cannot say more than it says, so the reason goes to the log; without this line the stale screen had no trace.
                val line = WriteFailure.report(e) { app.prefs.recordWriteFailure(it) }
                WriteTrace.log("io[" + label + "] snapshot reread failed: " + line)
                null
            }
            // The snapshot write and the caller's own follow-up (popping a form, pushing the next screen) decide what is on screen
            // next, so they are written on the main thread explicitly. A continuation that comes back on a worker leaves the
            // composition waiting for an event that never comes: the form stays up with its save button disabled and nothing moves.
            withContext(Dispatchers.Main.immediate) {
                WriteTrace.log("io[" + label + "] state written and then() runs, fresh=" + (fresh != null))
                if (fresh != null) snap = fresh
                then(written, fresh ?: snap ?: sn)
            }
        }
    }
    LaunchedEffect(boxIncoming) {
        val file = boxIncoming ?: return@LaunchedEffect
        // "No box" is decided here, from the box itself, so it cannot stand in for every way an import can fail: a
        // refused or damaged file, and an import that threw, each say what they are.
        val identity = PrefsBoxIdentity(app.prefs)
        // The shared box belongs to the business mode only: a box file that arrives while the personal mode is active is not
        // imported anywhere (not into personal, and not queued for later behind the owner's back).
        val hasBox = identity.boxId != null && app.mode() == Mode.BUSINESS
        // The import runs once per incoming file. A re-lock cancels this effect (the lock screen replaces everything below it)
        // before it clears the request, and it runs again on unlock. The outcome of an import that applied is stored in
        // firstBoxRun, by BoxFile.seq, INSIDE the hop: withContext hands its result back to the caller's dispatcher with a
        // prompt cancellation guarantee, so a cancel that lands while the import runs discards the returned value even though
        // the import itself finishes. The second run finds the stored outcome, shows the first run's real counts through
        // importOutcomeText instead of a bare "nothing new", and does not import the file again (so no second box.import audit
        // row). Only an import that applied (ok) is stored: a refused or failed file may be tried again.
        val earlier = firstBoxRun[file.seq]
        val outcome = earlier ?: if (hasBox) withContext(Dispatchers.IO) {
            val r = runCatching { SharedBoxController(app, s, identity, app.mode()).importFile(file.uri) }.getOrNull()
            if (r != null && r.ok) firstBoxRun[file.seq] = r
            r
        } else null
        // The snapshot is read before the block, so the block itself never suspends and a frame cannot land between the result
        // and the book it describes. If the stored outcome is missing on a re-run (the activity was recreated, or the unlock came
        // before the first import finished), the file is imported again; that is safe because the import merges by operation id
        // and an already-applied file decides SAME (SharedBox.merge), so no money row is written twice, but that run writes one
        // more box.import audit row and may update member-seen.
        val fresh = if (outcome != null && outcome.ok) {
            withContext(Dispatchers.IO) { runCatching { s.snapshot() }.getOrNull() }
        } else null
        onMain("boxImport") {
            // A box file that arrives while the personal mode is active is not imported, and the owner is told why: this phone IS in a box,
            // so "not in a box yet" would be false.
            boxImport = if (identity.boxId != null && app.mode() != Mode.BUSINESS) S.boxImportBusinessOnly to true else importOutcomeText(hasBox, outcome)
            if (fresh != null) snap = fresh
            // Handled once and cleared, so a re-lock and unlock (or any other return to this screen) cannot apply it again.
            onBoxHandled(file)
        }
    }
    BackHandler(enabled = stack.size > 1) { pop() }
    // Back from another bottom tab goes to Home first; the app closes only from Home.
    BackHandler(enabled = stack.size == 1 && stack.last() is Route.Main && tab != 0) { tab = 0 }

    val currentRoute = stack.last()
    LaunchedEffect(currentRoute) {
        val hasTop = currentRoute !is Route.Welcome && currentRoute !is Route.ModeChoice
        val hasBottom = currentRoute is Route.Main
        onBarsChanged(hasTop, hasBottom)
    }
    // Keyed on the route, not on sn.business: that row is the shop's name, and a book made by a switch has none until it is named, so
    // gating on it hid the gear on the very book the owner had just switched to. Settings is where the name is typed, and the row is
    // made by that save (renameBusiness), so the screen that fixes an unnamed book must be reachable from it.
    val canOpenSettings =
        currentRoute !is Route.Welcome &&
        currentRoute !is Route.ModeChoice &&
        currentRoute !is Route.Profile &&
        currentRoute !is Route.Restore &&
        currentRoute !is Route.Settings
    // The mode switch rides the shared TopBar, so every screen that has a header carries it and no screen passes it down.
    //
    // A switch clears the stack and opens the other book, so anything typed and not saved on the screen behind it is gone. A form that
    // already asks before Back throws its typing away asks for the switch too, because GuardedExit wraps its bar and routes the chip
    // through the form's own guard: AddParty, AddEntry and AddCash all keep the chip for that reason. The screens listed
    // here hold unsaved typing with no guard to route the switch through: Settings edits the shop's name in place, Rates and Currencies
    // type a rate, SharedBox types a box name and a join code, License types a token, the party screen's wallet tile types a deposit,
    // Allocate types an amount against a payment, and Details keeps a note and a date draft in its dialogs. Security has no text input and
    // Details' drafts sit in modal dialogs that already cover the header, so both are on the safe side of that call rather than because a
    // tap reaches them today. First run (Welcome, Profile), restore and backup, and NewTx are out because there is no book yet or the form
    // is the whole screen. A read-only screen keeps the chip, because it holds nothing to lose: the cashbook's search box is a query and
    // not a draft, and the log is a log.
    val chipRouteAllowed = when (currentRoute) {
        Route.Welcome, Route.ModeChoice, Route.Profile, Route.NewTxType, Route.Backup, Route.Settings, Route.Security,
        Route.Rates, Route.Currencies, Route.SharedBox,
        is Route.Restore, is Route.Allocate, is Route.Party, is Route.License, is Route.Details, is Route.NewTx -> false
        else -> true
    }
    // Gated on the route alone, never on sn.business: that row is the shop's NAME, and only setupBusiness writes it. A book made by a
    // switch has no name row yet, so gating on it hid the chip on exactly the book the owner had just switched to, with no way back in
    // that session. A route that is not in the list above is a screen of an open book, which is all the switch needs.
    val modeChip = if (chipRouteAllowed) ModeChip(
        book = if (app.mode() == Mode.BUSINESS) S.modeBusiness else S.modePersonal,
        // A switch lands on Home, and switchMode sets that itself when the other book is open: setting it here would move the owner to
        // Home on a switch that was REFUSED (restore staged or in flight, or a create or open that failed), and the sentence would then
        // appear over a screen they never asked for.
        onSwitch = { switchMode(if (app.mode() == Mode.BUSINESS) Mode.PERSONAL else Mode.BUSINESS) },
        refusal = switchRefusal,
    ) else null
    CompositionLocalProvider(
        LocalOnOpenSettings provides (if (canOpenSettings) ({ push(Route.Settings) }) else null),
        LocalModeChip provides modeChip,
    ) {
    // The one skippable prompt, once per book (backup_prompt_seen is a per-mode pref): a book that has just been made has no backup, and
    // the key that opens it is wrapped in this phone's keystore, so an unbacked book is unrecoverable if the phone dies. The personal
    // book has its own approved wording; any other book uses the app's general backup wording. "لاحقًا" dismisses it for good.
    // The dismissal has to be state, not the pref read alone: a pref read in composition does not redraw, so "لاحقًا" wrote the pref and
    // left the dialog on screen. Keyed on the mode, so a book that is switched to is asked for itself (the pref is per mode).
    var backupPromptDone by remember(app.mode()) { mutableStateOf(app.prefs.backupPromptSeen) }
    // The owner's call (12 Dec 2026): a banner on Home, not a dialog over the book. It is drawn as Home's first item, so it never covers
    // the book and never swallows a tap meant for it.
    val backupBanner: (@Composable () -> Unit)? =
        if (currentRoute is Route.Main && shouldShowBackupPrompt(backupPromptDone)) {
            ({
                BackupBanner(mode = app.mode(),
                    onPickFolder = { backupPromptDone = true; app.prefs.backupPromptSeen = true; push(Route.Backup) },
                    onLater = { backupPromptDone = true; app.prefs.backupPromptSeen = true },
                )
            })
        } else null
    pendingCreate?.let { pc ->
        val book = if (pc.mode == Mode.PERSONAL) S.modePersonal else S.modeBusiness
        QayyidDialog(
            onDismiss = { pendingCreate = null },
            title = S.modeCreateGoneTitle,
            content = { Text(S.modeCreateGoneBody(book, pc.cashRows), modifier = Modifier.testTag("book_gone_body")) },
            confirmButton = {
                TextButton(onClick = {
                    pendingCreate = null
                    // The merchant has said yes in words that name the book and the empty one it becomes: only now is a book made.
                    switchMode(pc.mode, confirmedCreate = true)
                }, modifier = Modifier.testTag("book_gone_confirm")) { Text(S.modeCreateGoneConfirm) }
            },
            dismissButton = { TextButton(onClick = { pendingCreate = null }, modifier = Modifier.testTag("book_gone_cancel")) { Text(S.back) } },
        )
    }
    when (val r = currentRoute) {
        // First run asks which book this phone starts with before anything is made: the choice decides which book is created, and the
        // name screen that follows names that book (a switch lands on Profile for the same reason, so a book is never opened unnamed).
        Route.Welcome -> WelcomeScreen({ push(Route.ModeChoice) }, { push(Route.Restore(false)) })
        Route.ModeChoice -> ModeChoiceScreen(
            onPick = { target ->
                // Picking the book that is already the active mode is only the name screen (on a fresh install the active mode is
                // business, and its database is not made yet). The other book is made and opened by switchMode, which lands on the same
                // screen: one place makes a book, and its refusals are reported the same way here as on a switch from a screen.
                if (app.mode() == target) push(Route.Profile) else switchMode(target, landOn = Route.Profile, toastOnRefusal = true)
            },
            onBack = { pop() },
        )
        Route.Profile -> ProfileScreen(
            onDone = { name, country, cur, onFail ->
                io({ s.setup(name, country, listOf(cur)) }, onFail) { res, _ -> if (res is Result.Ok) { stack.clear(); stack.add(Route.Main) } else { onFail(); toast((res as? Result.Err)?.let { S.errLine(it.error) } ?: S.errGeneric) } }
            }, onBack = { pop() },
        )
        Route.Main -> MainScaffold(
            tab, { tab = it }, sn, cashMode = app.mode(),
            onNewDebt = { push(Route.NewTx()) },
            onNewPayment = { push(Route.NewTx()) },
            // The floating button asks the type first, then opens the form that fits it.
            onNewTx = { push(Route.NewTxType) },
            // From the debts tab the direction is already known, so the form opens on that side instead of asking the type again.
            onNewTxSide = { side -> push(Route.NewTx(side)) },
            onAddParty = { push(Route.AddParty(it)) },
            onParty = { id, side -> push(Route.Party(id, side)) },
            // An archived party comes back from the archived view of the party list, with the audit row the delete left.
            onRestoreParty = { id ->
                io(work = { s.restoreParty(id) }, label = "restoreParty") { res, _ ->
                    if (res is Result.Err) toastIfErr(res) else toast(S.partyRestored)
                }
            },
            onArchived = { push(Route.Archived) },
            onEntry = { push(Route.Details(it)) },
            onMore = {
                when (it) {
                    "cashbook" -> push(Route.Cashbook)
                    "budgets" -> push(Route.Budgets)
                    "backup" -> push(Route.Backup)
                    "security" -> push(Route.Security)
                    "rates" -> push(Route.Rates)
                    "search" -> push(Route.Search)
                    "editlog" -> push(Route.EditLog)
                    "archived" -> push(Route.Archived)
                    "about" -> push(Route.About)
                    "license" -> push(Route.License())
                    else -> push(Route.Settings)
                }
            },
            cashbookEnabled = cashbookEnabled,
            cashSnap = cashSnap,
            onAddCash = { kind -> push(Route.AddCash(kind)) },
            cashUnreadable = cashError != null,
            cashUnreadableTitle = cashError?.let { unreadableView(it.afterRestore, it.hasBackupCopy, it.openFailedAfterRestore).title } ?: S.cashUnreadableTitle,
            backupBanner = backupBanner,
        )
        Route.Cashbook -> if (cashError != null) CashbookUnreadableScreen(cashError!!.hasBackupCopy, cashError!!.afterRestore, { cashRun({ app.cashbook.restoreBackupCopy() }) }, { pop() }, cashError!!.openFailedAfterRestore) else CashbookScreen(
            ledger = sn,
            cash = cashSnap,
            onAddCash = { kind -> push(Route.AddCash(kind)) },
            onDeleteManual = { id ->
                val original = cashSnap.entries.firstOrNull { it.id == id }
                cashRun({
                    val fresh = app.cashbook.cancelEntry(id)
                    val cancelled = fresh.entries.firstOrNull { it.id == id }
                    if (original != null && cancelled != null) try {
                        s.auditCashbook("cashbook.cancel", id, CashAudit.before(original), CashAudit.cancelled(cancelled))
                    } catch (e: Exception) {
                        val line = WriteFailure.report(e) { app.prefs.recordWriteFailure(it) }
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            android.widget.Toast.makeText(app, line, android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                    fresh
                }, label = "cancelCashEntry")
            },
            onOpenLinkedEntry = { id -> push(Route.Details(id)) },
            onBack = { pop() },
        )
        is Route.AddCash -> if (cashError != null) CashbookUnreadableScreen(cashError!!.hasBackupCopy, cashError!!.afterRestore, { cashRun({ app.cashbook.restoreBackupCopy() }) }, { pop() }, cashError!!.openFailedAfterRestore) else AddCashEntryScreen(
            initialKind = r.kind,
            ledger = sn,
            cash = cashSnap,
            onSave = { kind, cat, cur, minor, dateIso, note, key, done ->
                cashRun({
                    val fresh = app.cashbook.addEntry(kind, cat, cur, minor, dateIso, note)
                    // The entry is in the file: marked before anything can cancel this coroutine, so a restored form
                    // reads the marker and closes instead of adding the same movement twice.
                    if (!app.prefs.markSaveLanded(key)) app.prefs.recordWriteFailure(java.io.IOException("save marker not persisted"))
                    // A save that landed is the proof the book writes again, so the notice Home shows about a refused write is
                    // about the past and goes (main's instruction, 22 Dec 2026). The ring itself is diagnostics and stays readable
                    // until the next failure overwrites it.
                    else app.prefs.clearWriteFailures()
                    // A manual cash movement is added to a file that keeps no history of its own, so the book's log records it:
                    // the entry the write just made is the one named, and nothing is written if the write was refused.
                    fresh.entries.firstOrNull()?.let { added ->
                        // The movement is already saved, so a refused audit write must not undo it; but it must not vanish
                        // either. It goes to the same failure sink every other write path uses, with no new wording and no toast,
                        // the way the delete's audit write is told about.
                        try {
                            s.auditCashbook("cashbook.add", added.id, null, CashAudit.before(added))
                        } catch (e: Exception) {
                            WriteFailure.report(e) { app.prefs.recordWriteFailure(it) }
                        }
                    }
                    fresh
                }, after = { done(true); pop() }, onFail = { done(false) }, label = "addCashEntry")
            },
            onAddCategory = { kind, name ->
                cashRun({ app.cashbook.addCategory(kind, name) })
            },
            onRenameCategory = { kind, oldName, newName ->
                // The budget lines that name this category move with it, in the same action. Spending is matched by the category's text
                // (BudgetSpending.kt:23), so a line left on the old name reads zero spent against a full budgeted amount while the money
                // sits under the new name (17 Dec 2026). Expenses only: a budget counts expense rows and nothing else.
                renameCategoryEverywhere(kind, oldName, newName)
            },
            onRemoveCategory = { kind, name ->
                // A category that entries still point at is refused with the number of them, not dropped from the picker while the rows keep
                // it: the filter and the add form would stop offering it and every total would still carry it (17 Dec 2026).
                val used = app.cashbook.snapshot().entries.count { it.kind == kind && it.category == name }
                if (used > 0) toast(S.cashCategoryInUse(used))
                else scope.launch {
                    // A category a budget line still names is refused too, and the number of lines is said. Renaming moves those
                    // lines with it (renameCategoryEverywhere), so a delete that left them behind would leave a line pointing at a
                    // name the cashbook no longer offers: it spends 0 all period and reads «0 / 200,000» against a category that is
                    // gone (main's sweep, 22 Dec 2026). A budgets file that cannot be read is already reported at launch, so it does
                    // not block a cashbook action: the delete proceeds and nothing new is orphaned that he can see.
                    val planned = if (kind == CashKind.EXPENSE) withContext(Dispatchers.IO) {
                        runCatching { BudgetBook.of(app, app.mode()).load()?.sumOf { b -> b.lines.count { it.category == name } } ?: 0 }
                            .getOrDefault(0)
                    } else 0
                    withContext(Dispatchers.Main.immediate) {
                        val refusal = categoryDeleteRefusal(used, planned)
                        if (refusal != null) toast(refusal)
                        else cashRun({ app.cashbook.removeCategory(kind, name) })
                    }
                }
            },
            onResetCategories = { kind ->
                // A reset drops every custom category at once, so it is refused while live entries still name one: the tap
                // says how many entries would lose their name instead of doing nothing (17 Dec 2026).
                val dropped = app.cashbook.resetWouldDropInUse(kind)
                if (dropped.isNotEmpty()) toast(S.cashResetRefused(dropped.sumOf { it.second }))
                else cashRun({ app.cashbook.resetCategories(kind) })
            },
            onBack = { pop() },
            wasSaved = { k -> app.prefs.saveLanded(k) },
            forgetSave = { k -> app.prefs.forgetSaveLanded(k) },
            initialCategory = r.initialCategory,
            initialCurrency = r.initialCurrency,
        )
        Route.Search -> SearchScreen(sn,
            onOpenParty = { id, side -> push(Route.Party(id, side)) },
            onAddParty = { side -> push(Route.AddParty(side)) },
            personal = app.mode() == Mode.PERSONAL,
            onOpenEntry = { push(Route.Details(it)) },
        )
        Route.NewTxType -> NewTxTypeScreen(
            cashbookEnabled = cashbookEnabled,
            onDebt = { side -> pop(); push(Route.NewTx(side)) },
            onCash = { kind -> pop(); push(Route.AddCash(kind)) },
            onBack = { pop() },
        )
        is Route.NewTx -> NewTxScreen(sn,
            presetSide = r.side,
            onPicked = { debt, id, side -> pop(); push(Route.AddEntry(debt, id, side)) },
            onAddNamed = { name, side, _, _ ->
                // The name he typed is carried into the person form, which is the only place the phone number is entered.
                // Before this the picker created the person here with no phone and never showed the form.
                pop(); push(Route.AddParty(side, null, name, thenEntry = true))
            },
            onAddByPhone = { side, phone -> pop(); push(Route.AddParty(side, phone)) },
            onBack = { pop() },
        )
        Route.Backup -> BackupScreen(app, { push(Route.Restore(true)) }) { pop() }
        is Route.Restore -> RestoreScreen(app, r.hasData, { pop() }) { applyRestore() }
        Route.EditLog -> EditLogScreen(load = { withContext(Dispatchers.IO) { s.auditLog() } }, onBack = { pop() })
        Route.Archived -> ArchivedPartiesScreen(sn, onRestore = { id ->
            io(work = { s.restoreParty(id) }, label = "restoreParty") { res, fresh ->
                if (res is Result.Err) toastIfErr(res) else { snap = fresh; toast(S.partyRestored) }
            }
        }, onBack = { pop() })
        Route.Budgets -> {
            // The budgets of the book he is standing in: the shop's file and the shop's categories in the shop, the personal ones in the
            // personal book. The seam is what makes this one screen for both, and the categories below come from the same book's cashbook,
            // so a budget can never be measured against another book's spending.
            val bookMode = app.mode()
            val budgetBook = remember(bookMode) { BudgetBook.of(app, bookMode) }
            // Null means the file is there and could not be read, which is a defect and not an empty book: it is recorded rather than
            // drawn as "no budgets yet", so a budget that vanishes on reopen leaves a line behind instead of a clean-looking screen.
            val loadedBudgets = remember(budgetBook) { budgetBook.load() }
            // Read once: null is "the file is there and could not be read", and every write below refuses while it is true, because the
            // empty list is a baseline for a book with no budgets and not a description of a file nobody could open (audit, 19 Dec 2026).
            val budgetsUnreadable = loadedBudgets == null
            var budgets by remember { mutableStateOf(loadedBudgets ?: emptyList()) }
            LaunchedEffect(loadedBudgets) {
                // Recorded as a startup READ failure so Home can say one plain line about it, and cleared the moment the file reads
                // again: a notice about a read that now works would be a lie about the present (audit, 20 Dec 2026).
                if (loadedBudgets == null) app.prefs.recordStartupReadFailure("budgets") else app.prefs.clearStartupReadFailures()
            }
            // Read once per snapshot rather than once per line: a budget of eight lines would otherwise walk the cashbook eight times.
            val cashItems = remember(sn, cashSnap) { CashbookAggregator.unifiedItems(sn, cashSnap) }
            BudgetsScreen(
                budgets = budgets,
                today = LocalClock.today().toString(),
                categories = cashSnap.categoriesFor(CashKind.EXPENSE),
                // Every currency the app offers, not only the ones this book already has rows in: a budget is a plan for money he intends to
                // spend, so it must be able to name a currency the book has never recorded anything in yet. The book's own currencies follow
                // the offered list, so a code outside it (a restore, an import) still appears and a budget already written in it stays editable.
                currencies = Currencies.offeredFor(sn.displayBase),
                items = cashItems,
                unreadable = budgetsUnreadable,
                onAdd = { name, cur, period, lines, done ->
                    val b = Budgets.Budget(java.util.UUID.randomUUID().toString(), name, cur, period, lines)
                    val next = budgets + b
                    // The screen waits for this answer: it closes the sheet and confirms only when ok is true, and keeps the sheet open
                    // with the reason when it is false. Nothing here claims a save before the file says so.
                    // Read again at the point of writing, not only when the screen opened: a file that became unreadable while the screen
                    // was open must not be replaced by the empty baseline the screen is holding (audit, 19 Dec 2026).
                    io({ budgetWrite({ budgetBook.readable() }, { budgetBook.save(next) }) }, label = "budgetSave") { outcome, _ -> if (outcome == BUDGET_SAVED) budgets = next; done(outcome) }
                },
                // An edit replaces the entry with the same id: the store writes the whole list, so nothing else about the budget moves.
                onEdit = { id, name, cur, period, lines, done ->
                    val next = budgets.map { b -> if (b.id == id) b.copy(name = name, currency = cur, period = period, lines = lines) else b }
                    io({ budgetWrite({ budgetBook.readable() }, { budgetBook.save(next) }) }, label = "budgetSave") { outcome, _ -> if (outcome == BUDGET_SAVED) budgets = next; done(outcome) }
                },
                // A budget holds no entries of its own - it is a lens over the cashbook - so removing one never touches money.
                onDelete = { id ->
                    val next = budgets.filterNot { it.id == id }
                    // Two outcomes, two sentences: a file that cannot be read is not a write that failed, and telling him to look for a
                    // corrupt file when the save simply did not happen sends him the wrong way (audit, 19 Dec 2026).
                    io({ if (!budgetBook.readable()) 0 else if (budgetBook.save(next)) 1 else 2 }, label = "budgetDelete") { outcome, _ ->
                        if (outcome == 1) {
                            budgets = next
                            // The warnings this budget already spoke are forgotten with it, so the file cannot grow for ever and a book
                            // restored from a backup cannot carry an id that has already said its piece (17 Dec 2026).
                            runCatching { BudgetWarningMemory(app, bookMode).forgetBudget(id) }
                        } else toast(if (outcome == 0) S.budgetsUnreadableDelete else S.budgetDeleteFailed)
                    }
                },
                onBack = { pop() },
                bookName = sn.business?.name ?: S.appName,
            )
        }
        Route.SharedBox -> SharedBoxScreen(sn, s, onChanged = { io({ Unit }) { _, fresh -> snap = fresh } }, onBack = { pop() })
        Route.Rates -> RatesScreen(sn,
            onPickDisplay = { c -> io({ s.setFxBase(c) }) { res, _ -> toastIfErr(res) } },
            onBack = { pop() },
        )
        Route.Currencies -> CurrenciesScreen(sn,
            cashCounts = cashSnap.entries.groupingBy { it.currency }.eachCount(),
            refusal = currencyRefusal,
            onDismissRefusal = { currencyRefusal = null },
            onToggle = { code, on ->
                // The counts above come from a substituted empty snapshot when the cashbook could not be read, so a currency that holds
                // cash rows would look free to switch off and the guard would be weakened by a failure (deep check, 22 Dec 2026). Fail
                // closed: with no readable cashbook there is no honest count, so the switch is refused and the reason is said.
                if (cashError != null) currencyRefusal = LedgerError.CashbookUnreadable
                else io({ s.setCurrencyEnabled(code, on, cashSnap.entries.count { it.currency == code }) }) { res, _ ->
                    if (res is app.qayyid.domain.Result.Err) currencyRefusal = res.error
                }
            },
            onAdd = { code ->
                io({ s.setCurrencyEnabled(code, true, 0) }) { res, _ ->
                    if (res is app.qayyid.domain.Result.Err) currencyRefusal = res.error
                }
            },
            onSetDefault = { code -> io({ s.setDefaultCurrency(code) }) { res, _ -> toastIfErr(res) } },
            onBack = { pop() },
        )
        is Route.License -> LicenseScreen(app, r.note) { pop() }
        Route.About -> AboutScreen { pop() }
        Route.Security -> SecurityScreen(app, onSecureChange) { pop() }
        Route.Settings -> SettingsScreen(sn, theme, onTheme, { code -> io({ s.changeCountry(code) }) { res, _ -> toastIfErr(res) } },
            onShopName = { n, done -> io({ s.renameShop(n) }) { res, _ -> if (res is Result.Ok) done() else toast((res as? Result.Err)?.let { S.errLine(it.error) } ?: S.errGeneric) } },
            onCurrencies = { push(Route.Currencies) }, onRates = { push(Route.Rates) },
            onCashbookToggle = { cashbookEnabled = it },
            // null outside business, not a no-op lambda: the screen draws the row only when this is not null, so there is no dead button.
            onSharedBox = if (app.mode() == Mode.BUSINESS) ({ push(Route.SharedBox) }) else null) { pop() }
        is Route.AddParty -> AddPartyScreen(r.side, r.prefillPhone, r.prefillName, { name, phone, c, sp, onFail ->
            io({ s.addParty(name, phone, c, sp) }, onFail, "addParty") { res, _ ->
                if (res is Result.Ok) {
                    pop()
                    // The picker's own add row: the person form is where the phone number is typed, and the debt he was
                    // recording continues with that person once he saves (his report, 13 Dec 2026: the phone no longer
                    // appeared while recording a debt, because the picker made the person with no phone and no form).
                    //
                    // The side he lands on is the role he SAVED, not the side the form happened to open with. Opening with the
                    // form's own side sent a supplier-only save from «الكل» or «العملاء» to the receivable profile: an empty
                    // screen with receivable actions for a party that has no receivable side at all, and a follow-up entry there
                    // could grant the missing role and save on the wrong side (Fateh's read, 13 Dec 2026). When the saved roles
                    // include the side the form was opened with, that side is kept, so a party saved with both roles keeps the
                    // merchant's own context.
                    //
                    // The two destinations want different things, so they are named separately rather than one rule covering both:
                    // - the party's profile routes by the saved role, because the profile is about the party;
                    // - the movement keeps the side the merchant was already on, because he chose the direction of that movement
                    //   before he added the person, and a role picked in a form must not flip the side of his entry (Fateh's
                    //   scope note, 13 Dec 2026). A supplier-only party can carry a receivable entry if that is what he recorded.
                    val savedRoleSide = when {
                        c && r.side == Side.RECEIVABLE -> Side.RECEIVABLE
                        sp && r.side == Side.PAYABLE -> Side.PAYABLE
                        c -> Side.RECEIVABLE
                        sp -> Side.PAYABLE
                        else -> r.side
                    }
                    if (r.thenEntry) push(Route.AddEntry(true, res.value, r.side)) else push(Route.Party(res.value, savedRoleSide))
                }
                else if ((res as? Result.Err)?.error == LedgerError.FreeLimitReached) { pop(); push(Route.License(S.errLimit)) }
                else { onFail(); toast((res as? Result.Err)?.let { S.errLine(it.error) } ?: S.errGeneric) }
            }
        }, { pop() })
        is Route.Party -> PartyProfileScreen(sn, r.id, r.side,
            onDebt = { push(Route.AddEntry(true, r.id, r.side)) },
            onPayment = { push(Route.AddEntry(false, r.id, r.side)) },
            onEntry = { push(Route.Details(it)) }, onBack = { pop() },
            onWalletDeposit = { cur, amt ->
                io({ s.depositToWallet(r.id, r.side, cur, amt, LocalClock.today().toString()) }) { res, _ ->
                    // The deposit field takes more digits than the ledger does, so a deposit above the limit comes back as
                    // AmountTooLarge, and toastIfErr gives it the line the entry screens give that same refusal. Every other
                    // refusal gets its own line from the same place.
                    toastIfErr(res)
                }
            })
        is Route.AddEntry -> AddEntryScreen(sn, r.debt, r.partyId, r.side,
            save = { debt, pid, side, cur, amt, note, dateIso, dueIso, key, done ->
                io({
                    val r = if (debt) s.addDebt(pid, side, cur, amt, note, dateIso, dueIso) else s.addPayment(pid, side, cur, amt, note, dateIso)
                    // Marked the moment the write returns, on the same IO hop and with no suspension point between: a
                    // recreation that cancels the coroutine before then() runs still leaves this evidence behind, so the
                    // restored form cannot save the same amount again.
                    if (r is Result.Ok && !app.prefs.markSaveLanded(key)) app.prefs.recordWriteFailure(java.io.IOException("save marker not persisted"))
                    r
                }, { done(Result.Err(LedgerError.UnknownEntry)) }) { res, _ -> done(res) }
            },
            undo = { id, done -> io({ s.cancel(id) }, { done(Result.Err(LedgerError.UnknownEntry)) }) { res, _ -> done(res) } },
            snapshotNow = { snap ?: sn }, onClose = { pop() },
            cashbookEnabled = cashbookEnabled,
            wasSaved = { k -> app.prefs.saveLanded(k) },
            forgetSave = { k -> app.prefs.forgetSaveLanded(k) })
        is Route.Details -> EntryDetailsScreen(sn, r.entryId,
            onCancelEntry = { id, done -> io({ s.cancel(id) }, { done(Result.Err(LedgerError.UnknownEntry)) }) { res, _ -> done(res) } },
            onEditNote = { id, text, done -> io({ s.editNote(id, text) }, { done(Result.Err(LedgerError.UnknownEntry)) }) { res, _ -> done(res) } },
            onEditDate = { id, date, done -> io({ s.editEntryDate(id, date) }, { done(Result.Err(LedgerError.UnknownEntry)) }) { res, _ -> done(res) } },
            onAllocate = { id -> push(Route.Allocate(id)) },
            onBack = { pop() })
        is Route.Allocate -> {
            // The screen reads the stored rows and saves through PaymentAllocations; nothing is derived on the way.
            var allocView by remember(r.paymentId) { mutableStateOf<app.qayyid.data.PaymentAllocations.View?>(null) }
            var allocErr by remember(r.paymentId) { mutableStateOf<String?>(null) }
            var allocBusy by remember(r.paymentId) { mutableStateOf(false) }
            LaunchedEffect(r.paymentId) {
                try {
                    val v = withContext(Dispatchers.IO) { app.allocations().view(r.paymentId) }
                    onMain("allocationView") { if (v is Result.Ok) allocView = v.value else allocErr = S.errLine((v as Result.Err).error) }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) {
                    // The screen can only say "something went wrong", so the reason has to reach the log or it is gone: this is the same
                    // sink every other failed read and write uses, and the merchant's line is unchanged.
                    val line = WriteFailure.report(e) { app.prefs.recordWriteFailure(it) }
                    WriteTrace.log("allocationViewFailed: " + line)
                    onMain("allocationViewFailed") { allocErr = S.errGeneric }
                }
            }
            val v = allocView
            if (v == null) {
                Box(Modifier.fillMaxSize().background(LocalTokens.current.bg)) { TopBar(S.allocTitle, { pop() }) }
            } else {
                PaymentAllocationScreen(
                    view = v,
                    partyName = sn.party(v.payment.partyId)?.name ?: "",
                    busy = allocBusy,
                    errorText = allocErr,
                    title = S.allocTitle,
                    distributedLabel = S.allocDistributed,
                    remainingLabel = S.allocRemaining,
                    debtOpenLabel = S.allocDebtOpen,
                    exceedsPaymentText = S.errAllocExceedsPayment,
                    exceedsDebtText = S.errAllocExceedsDebt,
                    onSave = { allocs ->
                        allocBusy = true
                        io({ app.allocations().save(r.paymentId, allocs) }) { res, _ ->
                            allocBusy = false
                            if (res is Result.Ok) { pop() } else allocErr = S.errLine((res as Result.Err).error)
                        }
                    },
                    onBack = { pop() },
                )
            }
        }
    }
    // What an opened file did, over whatever screen the merchant was on. Nothing was applied before this line ran.
    boxImport?.let { (text, bad) ->
        AlertDialog(
            onDismissRequest = { boxImport = null },
            title = { Text(S.boxImport) },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { boxImport = null }) { Text(S.ok) } },
        )
    }
    }
}

/** A box file that arrived from outside the app. [seq] keeps two opens of the same file two separate arrivals. */
data class BoxFile(val uri: android.net.Uri, val seq: Long)

/**
 * A switch into a book that was on the phone before and is not any more: the book, and how many of its cashbook rows are still
 * on the device. Both are named in the confirmation, because a fresh ledger beside old cash rows is what looks like his own book.
 */
data class PendingCreate(val mode: Mode, val cashRows: Int)

private const val ACTION_VIEW = "android.intent.action.VIEW"

/**
 * Whether an opened intent carries one of our files. Kept pure and free of Android classes so it is tested on the JVM,
 * where every answer below is checked without an emulator.
 */
internal fun isBoxFileIntent(action: String?, uri: String?, type: String?): Boolean {
    if (uri == null) return false
    val path = uri.substringBefore('?').substringBefore('#')
    val looksOurs = path.endsWith("." + app.qayyid.data.SharedBoxFiles.EXTENSION, ignoreCase = true) ||
        type == app.qayyid.data.SharedBoxFiles.TYPE
    return action == ACTION_VIEW && looksOurs
}

/** The file a launched intent carries, when it is one of ours. Nothing else opens this app. */
private fun boxFileUri(intent: android.content.Intent?): android.net.Uri? {
    if (intent == null) return null
    return if (isBoxFileIntent(intent.action, intent.data?.toString(), intent.type)) intent.data else null
}

/**
 * Why a category cannot be deleted, or null when it can.
 *
 * Two counts, two sentences, and the order matters: a category with cashbook rows is refused with the number of rows, which is
 * the sentence he has read since 17 Dec 2026, and a category a budget line still names is refused with the number of lines,
 * because renaming moves those lines and deleting would leave them pointing at a name the book no longer offers (main's sweep,
 * 22 Dec 2026). Pure, so a JVM case can hold both without a screen.
 */
fun categoryDeleteRefusal(entries: Int, budgetLines: Int): String? = when {
    entries > 0 -> S.cashCategoryInUse(entries)
    budgetLines > 0 -> S.cashCategoryInUseByBudget(budgetLines)
    else -> null
}
