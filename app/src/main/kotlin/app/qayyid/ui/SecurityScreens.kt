package app.qayyid.ui

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import app.qayyid.P
import app.qayyid.S
import app.qayyid.data.BiometricUnlock
import app.qayyid.data.DeviceCredential
import app.qayyid.data.PinResult
import app.qayyid.data.PinTrace
import app.qayyid.domain.BiometricRules
import app.qayyid.domain.PinReset
import app.qayyid.data.Snapshot
import kotlinx.coroutines.delay

/** Dots plus number pad. Calls [onComplete] as soon as [length] digits are typed, then clears. */
@Composable
fun PinPad(length: Int, title: String, message: String?, enabled: Boolean = true, busy: Boolean = false, onComplete: (String) -> Unit) {
    val t = LocalTokens.current
    var pin by remember(length, title) { mutableStateOf("") }
    androidx.compose.runtime.DisposableEffect(length, title) {
        PinTrace.log("pad entered composition: length=" + length + " digits kept=0 (state created or reset because length or title changed)")
        onDispose { PinTrace.log("pad left composition or was reset: digits held=" + pin.length) }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = t.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("pin_title"))
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.testTag("pin_dots")) {
            repeat(length) { i ->
                Box(Modifier.size(16.dp).background(if (i < pin.length) t.navy else t.border, CircleShape))
            }
        }
        Spacer(Modifier.height(12.dp))
        // The key derivation takes about a second of pure CPU on a slow phone: the pad says it is working instead of looking dead.
        if (busy) androidx.compose.material3.CircularProgressIndicator(color = t.navy, strokeWidth = 2.dp, modifier = Modifier.size(18.dp).testTag("pin_busy"))
        else Text(message ?: " ", color = t.rust, fontSize = 14.sp, modifier = Modifier.testTag("pin_message"))
        Spacer(Modifier.height(8.dp))
        NumberPad(dot = false) { k ->
            if (!enabled || busy) { PinTrace.log("key ignored: enabled=" + enabled + " busy=" + busy + " digits held=" + pin.length); return@NumberPad }
            if (k == "⌫") { pin = pin.dropLast(1); PinTrace.log("backspace: digits held=" + pin.length) }
            else if (pin.length < length) {
                pin += k
                PinTrace.log("key accepted: digits held=" + pin.length + " of " + length)
                if (pin.length == length) { val done = pin; pin = ""; PinTrace.log("entry complete: digits cleared (reason: complete), handing to the check"); onComplete(done) }
            } else PinTrace.log("key ignored: already " + pin.length + " of " + length)
        }
    }
}

@Composable
fun LockScreen(app: QayyidApp, onUnlocked: () -> Unit) {
    val t = LocalTokens.current
    val pm = app.pin
    var msg by remember { mutableStateOf<String?>(null) }
    var locked by remember { mutableStateOf(pm.lockRemainingMs() > 0L) }
    var left by remember { mutableStateOf(0L) }
    // PBKDF2 is 100,000 sequential HMAC rounds and used to run inside the keypad callback, on the main thread, freezing the
    // unlock for about a second. It runs on Dispatchers.Default now and only the result comes back to the main thread.
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    androidx.compose.runtime.DisposableEffect(Unit) {
        PinTrace.log("lock screen composed")
        onDispose { PinTrace.log("lock screen disposed (a check still running is cancelled with it)") }
    }
    LaunchedEffect(locked) { // the wait is read from the monotonic clock in PinManager, never from the date on the phone
        while (true) { val r = pm.lockRemainingMs(); left = (r + 999) / 1000; if (r <= 0L) break; delay(500) }
        if (locked) { locked = false; msg = null }
    }
    // Fingerprint: only on top of the PIN. Every failure leaves the PIN pad as it is.
    val ctx = LocalContext.current
    val activity = remember(ctx) { BiometricUnlock.activityOf(ctx) }
    val offerBio = activity != null && BiometricRules.shouldOffer(app.prefs.biometricOn, pm.hasPin, remember { BiometricUnlock.state(ctx) })
    var bioMsg by remember { mutableStateOf<String?>(null) }
    var bioBlocked by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    fun askBio() {
        val a = activity ?: return
        if (asking) return
        asking = true; bioMsg = null
        BiometricUnlock.prompt(a, S.biometricPrompt, S.biometricUsePin) { r ->
            asking = false
            when (r) {
                BiometricRules.Result.Success -> onUnlocked()
                BiometricRules.Result.Dismissed -> {}
                BiometricRules.Result.Locked -> { bioMsg = S.biometricLocked; bioBlocked = true }
                BiometricRules.Result.Unavailable -> { bioMsg = S.biometricError; bioBlocked = true }
                BiometricRules.Result.SensorError -> bioMsg = S.biometricError
            }
        }
    }
    LaunchedEffect(offerBio) { if (offerBio) askBio() } // once when the lock screen appears
    // The way back from a forgotten PIN. The phone's own credential (pattern, PIN or fingerprint) confirms it, and only a
    // confirmed result clears the app PIN and opens the book; a dismissal or a back press changes nothing at all. The book is
    // not read, written or deleted here, and the PIN's attempt counter and wait stay as they were until a reset succeeds.
    // Offered only when the phone has a secure lock: without one there is nothing to confirm with, so the action is not shown.
    val resetOffered = remember(pm.hasPin, ctx) { PinReset.offered(pm.hasPin, DeviceCredential.available(ctx)) }
    var resetMsg by remember { mutableStateOf<String?>(null) }
    val resetLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        if (PinReset.apply(res.resultCode, pm)) { PinTrace.log("pin reset confirmed"); onUnlocked() }
        else PinTrace.log("pin reset not confirmed: result " + res.resultCode)
    }
    val dd = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(dd.density, minOf(dd.fontScale, 1.3f))) {
    BoxWithConstraints(Modifier.fillMaxSize().background(t.bg)) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = maxHeight).verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("🔒", fontSize = 40.sp)
            PinPad(pm.length, S.lockTitle, if (left > 0) "${S.pinWait}: ${S.secondsCount(left)}" else msg, enabled = left == 0L, busy = busy) { pin ->
                PinTrace.log("attempt received: length=" + pin.length + " busy=" + busy)
                if (!busy) {
                    busy = true
                    PinTrace.log("verification started")
                    scope.launch {
                        val r = withContext(Dispatchers.Default) { pm.verify(pin) }
                        // Back on the main thread before anything the composition reads is written. A state write made on a
                        // worker only reaches the composition when some other event happens to ask for a frame, and a run in
                        // which nothing else touched the screen left the lock screen up for 36 s with the unlock already decided.
                        withContext(Dispatchers.Main.immediate) {
                            busy = false
                            PinTrace.log("verification returned: " + r.javaClass.simpleName)
                            when (r) {
                                PinResult.Ok -> onUnlocked()
                                is PinResult.Wrong -> msg = "${S.pinWrong}. ${S.pinTriesLeft}: ${isolate(r.attemptsBeforeDelay.toString())}"
                                is PinResult.Locked -> { locked = true; msg = S.pinWrong }
                            }
                        }
                    }
                }
            }
            if (offerBio && !bioBlocked) { Spacer(Modifier.height(8.dp)); SoftButton(S.biometricUse, "bio_use") { askBio() } }
            bioMsg?.let { Spacer(Modifier.height(8.dp)); Text(it, color = t.textSecondary, fontSize = 14.sp, modifier = Modifier.testTag("bio_msg")) }
            if (resetOffered) {
                Spacer(Modifier.height(8.dp))
                SoftButton(S.pinForgot, "pin_forgot") {
                    val a = activity
                    val intent = a?.let { DeviceCredential.confirmIntent(it, S.pinForgot, S.lockTitle) }
                    // No intent means the system would not build the confirmation (no device lock, or it refused): say why
                    // and leave the pad up. A dismissal of the system screen is silent on purpose, the pad is unchanged.
                    if (intent == null) resetMsg = S.pinResetNoDeviceLock else resetLauncher.launch(intent)
                }
            }
            resetMsg?.let { Spacer(Modifier.height(8.dp)); Text(it, color = t.textSecondary, fontSize = 14.sp, modifier = Modifier.testTag("pin_reset_msg")) }
        }
    }
    }
}

/**
 * The screen a launch shows when the book it was told to open is not on the phone.
 *
 * Nothing is recorded in the other book until the merchant presses the button: the fault this closes is an app that opened the
 * business book as though it were the personal one, so he typed into a book he never chose. The line names the book and the
 * reason, and a cashbook that outlived its ledger is named too, because those rows are what make an empty replacement look like
 * his own book.
 */
@Composable
fun BookMissingScreen(fallback: app.qayyid.QayyidApp.ModeFallback, onOpenBusiness: () -> Unit) {
    val t = LocalTokens.current
    val book = if (fallback.saved == app.qayyid.data.Mode.PERSONAL) S.modePersonal else S.modeBusiness
    val other = if (fallback.saved == app.qayyid.data.Mode.PERSONAL) S.modeBusiness else S.modePersonal
    Column(
        Modifier.fillMaxSize().background(t.bg).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("⚠", fontSize = 40.sp)
        Spacer(Modifier.height(12.dp))
        Text(
            if (fallback.unreadable) S.modeUnreadableLine(book) else S.modeMissingLine(book),
            color = t.text, fontSize = 16.sp, modifier = Modifier.testTag("book_missing_line"),
        )
        if (fallback.cashRows > 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                S.modeCashbookLeftBehind(book, fallback.cashRows),
                color = t.amber, fontSize = 14.sp, modifier = Modifier.testTag("book_missing_cash"),
            )
        }
        Spacer(Modifier.height(20.dp))
        SoftButton(S.modeOpenOther(other), "book_missing_open_other") { onOpenBusiness() }
    }
}

private enum class SMode { MENU, LEN, NEW1, NEW2, OLD_CHANGE, OLD_DISABLE }

@Composable
fun SecurityScreen(app: QayyidApp, onSecureChange: () -> Unit, onBack: () -> Unit) {
    val t = LocalTokens.current
    val pm = app.pin
    val prefs = app.prefs
    var mode by remember { mutableStateOf(SMode.MENU) }
    var has by remember { mutableStateOf(pm.hasPin) }
    var len by remember { mutableStateOf(6) }
    var first by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    var autoLock by remember { mutableStateOf(prefs.autoLockSeconds) }
    var secure by remember { mutableStateOf(prefs.secureScreen) }
    var savedNote by remember { mutableStateOf(false) }
    val bctx = LocalContext.current
    val bioState = remember { BiometricUnlock.state(bctx) }
    var bioOn by remember { mutableStateOf(prefs.biometricOn) }
    var bioMsg by remember { mutableStateOf<String?>(null) }
    // Setting or checking a PIN runs PBKDF2 (100,000 HMAC rounds): on Dispatchers.Default, with the pad disabled and a
    // spinner shown, never inside the keypad callback on the main thread.
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    androidx.activity.compose.BackHandler(enabled = mode != SMode.MENU) { mode = SMode.MENU; msg = null }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.security) { if (mode == SMode.MENU) onBack() else { mode = SMode.MENU; msg = null } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (mode) {
                SMode.MENU -> {
                    HeroCard(positive = has) {
                        Text(if (has) "🔒 " + S.pinOn else S.pinOff,
                            color = if (has) heroTeal() else t.amber, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, modifier = Modifier.testTag("pin_state"))
                        if (savedNote) { Spacer(Modifier.height(4.dp)); Text(S.pinSaved, color = heroTeal(), modifier = Modifier.testTag("pin_saved")) }
                        Spacer(Modifier.height(6.dp))
                        Text(S.pinExplain, color = heroMuted(), fontSize = 14.sp)
                    }
                    if (!has) BigButton(S.pinEnable, "pin_enable") { mode = SMode.LEN }
                    else {
                        SoftButton(S.pinChange, "pin_change", Modifier.fillMaxWidth()) { mode = SMode.OLD_CHANGE; msg = null }
                        SoftButton(S.pinDisable, "pin_disable", Modifier.fillMaxWidth()) { mode = SMode.OLD_DISABLE; msg = null }
                        GroupCard {
                            Text(S.autoLock, color = t.text, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(0 to S.lockNow, 60 to S.lockMinute, 300 to S.lockFive).forEach { (sec, label) ->
                                    FilterChip(autoLock == sec, { autoLock = sec; prefs.autoLockSeconds = sec }, label = { Text(label) }, shape = RoundedCornerShape(12.dp), colors = qChipColors(), border = qChipBorder(autoLock == sec), modifier = Modifier.testTag("autolock_$sec"))
                                }
                            }
                        }
                    }
                    GroupCard { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(S.hideRecents, color = t.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                        Switch(secure, { secure = it; prefs.secureScreen = it; onSecureChange() },
                            colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = t.teal, checkedThumbColor = t.onTeal, uncheckedTrackColor = t.border, uncheckedThumbColor = t.textSecondary, uncheckedBorderColor = t.textSecondary),
                            modifier = Modifier.semantics { contentDescription = S.hideRecents }.testTag("secure_switch"))
                    } }
                    if (!secure) Text(S.hideRecentsOff, color = t.amber, fontSize = 14.sp)
                    GroupCard {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(S.biometricTitle, color = t.text, fontSize = 16.sp)
                                Text(
                                    when {
                                        !has -> S.biometricNeedPin
                                        bioState == BiometricRules.State.NONE_ENROLLED -> S.biometricNone
                                        bioState == BiometricRules.State.UNAVAILABLE -> S.biometricUnsupported
                                        else -> S.biometricNote
                                    }, color = t.textSecondary, fontSize = 13.sp)
                            }
                            Switch(bioOn && has, { want ->
                                if (!want) { bioOn = false; prefs.biometricOn = false; bioMsg = null }
                                else if (BiometricRules.canEnable(has, bioState)) {
                                    // Turning it on needs one good fingerprint, so a switch that cannot work is never left on.
                                    val a = BiometricUnlock.activityOf(bctx)
                                    if (a != null) BiometricUnlock.prompt(a, S.biometricPrompt, S.biometricUsePin) { r ->
                                        when (r) {
                                            BiometricRules.Result.Success -> { bioOn = true; prefs.biometricOn = true; bioMsg = null }
                                            BiometricRules.Result.Dismissed -> {}
                                            BiometricRules.Result.Locked -> bioMsg = S.biometricLocked
                                            else -> bioMsg = S.biometricError
                                        }
                                    }
                                }
                            }, enabled = (bioOn && has) || BiometricRules.canEnable(has, bioState),
                                colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = t.teal, checkedThumbColor = t.onTeal, uncheckedTrackColor = t.border, uncheckedThumbColor = t.textSecondary, uncheckedBorderColor = t.textSecondary),
                                modifier = Modifier.semantics { contentDescription = S.biometricTitle }.testTag("bio_switch"))
                        }
                    }
                    bioMsg?.let { Text(it, color = t.amber, fontSize = 14.sp, modifier = Modifier.testTag("bio_switch_msg")) }
                }
                SMode.LEN -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(len == 6, { len = 6 }, label = { Text(S.pinSix) }, shape = RoundedCornerShape(12.dp), colors = qChipColors(), border = qChipBorder(len == 6), modifier = Modifier.testTag("len_6"))
                        FilterChip(len == 4, { len = 4 }, label = { Text(S.pinFour) }, shape = RoundedCornerShape(12.dp), colors = qChipColors(), border = qChipBorder(len == 4), modifier = Modifier.testTag("len_4"))
                    }
                    BigButton(S.next, "len_next") { mode = SMode.NEW1 }
                }
                SMode.NEW1 -> PinPad(len, S.pinNew, msg) { first = it; msg = null; mode = SMode.NEW2 }
                SMode.NEW2 -> PinPad(len, S.pinConfirm, msg, busy = busy) { entered ->
                    if (!busy) {
                        if (entered != first) { msg = S.pinMismatch; mode = SMode.NEW1 }
                        else {
                            busy = true
                            scope.launch {
                                withContext(Dispatchers.Default) { pm.set(entered) }
                                // Same reason as the lock screen: the screen only follows a write made on the main thread.
                                withContext(Dispatchers.Main.immediate) { busy = false; has = true; savedNote = true; mode = SMode.MENU; msg = null }
                            }
                        }
                    }
                }
                SMode.OLD_CHANGE, SMode.OLD_DISABLE -> PinPad(pm.length, S.pinOld, msg, busy = busy) { pin ->
                    if (!busy) {
                        busy = true
                        scope.launch {
                            val r = withContext(Dispatchers.Default) { pm.verify(pin) }
                            // Same reason as the lock screen: the screen only follows a write made on the main thread.
                            withContext(Dispatchers.Main.immediate) {
                                busy = false
                                when (r) {
                                    PinResult.Ok -> if (mode == SMode.OLD_CHANGE) { len = pm.length; mode = SMode.LEN; msg = null } else { pm.clear(); prefs.biometricOn = false; bioOn = false; has = false; savedNote = false; mode = SMode.MENU }
                                    is PinResult.Wrong -> msg = "${S.pinWrong}. ${S.pinTriesLeft}: ${isolate(r.attemptsBeforeDelay.toString())}"
                                    is PinResult.Locked -> msg = S.pinWait
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(snap: Snapshot, theme: String, onTheme: (String) -> Unit, onCountry: (String) -> Unit, onShopName: (String, () -> Unit) -> Unit = { _, _ -> }, onCurrencies: () -> Unit, onRates: () -> Unit, onCashbookToggle: ((Boolean) -> Unit)? = null, onSharedBox: (() -> Unit)? = null, onBack: () -> Unit) {
    val t = LocalTokens.current
    var pick by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<String?>(null) }
    var editName by remember { mutableStateOf<String?>(null) }
    var nameBad by remember { mutableStateOf(false) }
    val country = snap.business?.country
    val cLabel = S.countries.firstOrNull { it.first == country }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.settings, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HeroCard {
                Text(S.shop, color = heroMuted(), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                Text(snap.business?.name ?: "", color = t.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(4.dp))
                Text((cLabel?.second ?: "") + " · " + S.currencyName(cLabel?.third ?: ""), color = heroMuted(), modifier = Modifier.testTag("country_now"))
            }
            SoftButton(if (isPersonalBook()) P.bookNameEdit else S.shopNameEdit, "shop_name_edit", Modifier.fillMaxWidth()) { editName = snap.business?.name ?: ""; nameBad = false }
            SoftButton(S.countryChange, "country_change", Modifier.fillMaxWidth()) { pick = true }
            // The two currency screens: what the book uses, and what every amount is also shown in. Both live in the book,
            // so both restore with it (they used to sit in prefs, which the backup never carried).
            SoftButton(S.allCurrenciesWord, "settings_currencies", Modifier.fillMaxWidth()) { onCurrencies() }
            SoftButton(S.ratesTitle, "settings_rates", Modifier.fillMaxWidth()) { onRates() }
            // Sharing the book with a partner's phone: a setting, because it changes how the book is kept, not a daily action.
            if (onSharedBox != null) SoftButton(S.boxTitle, "settings_box", Modifier.fillMaxWidth()) { onSharedBox() }
            SectionTitle(S.appearance)
            GroupCard {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("system" to S.themeSystem, "light" to S.themeLight, "dark" to S.themeDark).forEach { (id, label) ->
                        FilterChip(theme == id, { onTheme(id) }, label = { Text(label) }, shape = RoundedCornerShape(12.dp), colors = qChipColors(), border = qChipBorder(theme == id), modifier = Modifier.testTag("theme_$id"))
                    }
                }
            }
            val rctx = androidx.compose.ui.platform.LocalContext.current
            val qapp = rctx.applicationContext as app.qayyid.QayyidApp
            var cashOn by remember { mutableStateOf(qapp.prefs.cashbookEnabled) }
            Card { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text(S.cashbookSettingTitle, color = t.text, fontWeight = FontWeight.SemiBold)
                    Text(if (isPersonalBook()) P.cashbookNote else S.cashbookSettingNote, color = t.textSecondary, fontSize = 13.sp)
                }
                Switch(
                    checked = cashOn,
                    onCheckedChange = {
                        cashOn = it
                        qapp.prefs.cashbookEnabled = it
                        onCashbookToggle?.invoke(it)
                    },
                    colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = t.teal, checkedThumbColor = t.onTeal, uncheckedTrackColor = t.border, uncheckedThumbColor = t.textSecondary, uncheckedBorderColor = t.textSecondary),
                    modifier = Modifier.semantics { contentDescription = S.cashbookSettingTitle }.testTag("cashbook_switch"),
                )
            } }
            var remOn by remember { mutableStateOf(qapp.prefs.remindersOn) }
            // Whether Android will actually show a reminder: a system fact, not a preference, so it is read rather than stored, and it is kept
            // apart from the merchant's own switch. Three states and not one: the app's notifications off, no collection channel yet (a fresh
            // install, or one where the reminder has never run - nothing to warn about), and a channel the merchant muted.
            val notifStatus = remember { app.qayyid.data.AndroidNotificationStatus(rctx) }
            var delivery by remember { mutableStateOf(app.qayyid.data.reminderDelivery(notifStatus)) }
            // Re-read when the window regains focus, which is exactly what returning from the system settings is: the state can change without
            // anyone touching the switch, and the merchant should not have to toggle a preference to see the truth.
            val screenView = androidx.compose.ui.platform.LocalView.current
            DisposableEffect(screenView) {
                val l = android.view.ViewTreeObserver.OnWindowFocusChangeListener {
                    delivery = app.qayyid.data.reminderDelivery(notifStatus)
                }
                screenView.viewTreeObserver.addOnWindowFocusChangeListener(l)
                onDispose { screenView.viewTreeObserver.removeOnWindowFocusChangeListener(l) }
            }
            // The scheduling result is written after this row is composed (a launch attempt, or the switch below), so it is state too: a
            // pref read alone never redraws the warning.
            var remFailed by remember { mutableStateOf(qapp.prefs.remindersScheduleFailed) }
            // And it is written outside this screen as well: StartupTasks at launch, or the reminder attempt that follows a book switch.
            // The pref read above only holds the value as of the first composition, so a failure that landed while Settings was open would
            // wait for the next visit. The listener is the refresh, and its lifetime is the screen's: registered when Settings comes on
            // screen, dropped when it leaves. Both values are re-read, because the warning is shown only while reminders are on.
            //
            // Three things this has to get right. One object for both calls: the same SharedPreferences instance is registered on and
            // unregistered from, held in remSp, never re-fetched through a second accessor. A strong reference to the listener: this
            // effect's closure holds it for as long as the screen is on screen, because SharedPreferences keeps listeners weakly. And only
            // the two keys this row reads: every settings write in the app lands in the same file.
            // The update is marshalled to the main thread. Today both writers are already on it (the startup effect at MainActivity.kt:441
            // and switchMode's own scope at :349), so the post is a guard, not a fix for a write that is off-main now: Reminders.schedule is
            // a plain function that runs on whatever thread calls it, and Compose state is main-thread only.
            val remSp = qapp.prefs.sp
            DisposableEffect(remSp) {
                val main = android.os.Handler(android.os.Looper.getMainLooper())
                val l = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    // A null key is a clear(), which changes both values.
                    if (key == null || qapp.prefs.isReminderRowKey(key)) main.post {
                        remFailed = qapp.prefs.remindersScheduleFailed
                        remOn = qapp.prefs.remindersOn
                    }
                }
                remSp.registerOnSharedPreferenceChangeListener(l)
                onDispose { remSp.unregisterOnSharedPreferenceChangeListener(l) }
            }
            // Android 13+: an app that targets 33 or higher is never asked automatically. Without this request the daily reminder can never be shown.
            // The permission answer is one of the ways this state changes, so the row re-reads it here as well.
            val notifAsk = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
                delivery = app.qayyid.data.reminderDelivery(notifStatus)
            }
            Card { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text(S.reminderSwitch, color = t.text, fontWeight = FontWeight.SemiBold)
                    Text(S.reminderSwitchNote, color = t.textSecondary, fontSize = 13.sp)
                    // The alarm is one for both modes, so the failure is shared; the warning is shown only in a mode whose reminders are on.
                    if (remFailed && remOn) Text(S.reminderScheduleFailed, color = t.rust, fontSize = 12.sp,
                        modifier = Modifier.testTag("reminders_schedule_failed"))
                    // Shown only while reminders are on: the switch is the merchant's intent, this line is whether it can be carried out. The
                    // switch itself does not move - nothing here turns his reminders off behind his back.
                    val blocked = when (delivery) {
                        app.qayyid.data.ReminderDelivery.APP_OFF -> S.reminderBlockedApp
                        app.qayyid.data.ReminderDelivery.CHANNEL_MUTED -> S.reminderBlockedChannel
                        app.qayyid.data.ReminderDelivery.ALLOWED -> null
                    }
                    if (remOn && blocked != null) Text(blocked, color = t.rust, fontSize = 12.sp,
                        modifier = Modifier.testTag("reminders_blocked"))
                }
                Switch(checked = remOn, onCheckedChange = {
                    remOn = it; qapp.prefs.remindersOn = it; app.qayyid.data.Reminders.schedule(qapp); remFailed = qapp.prefs.remindersScheduleFailed
                    if (it && android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(rctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) notifAsk.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                },
                    colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = t.teal, checkedThumbColor = t.onTeal, uncheckedTrackColor = t.border, uncheckedThumbColor = t.textSecondary, uncheckedBorderColor = t.textSecondary),
                    modifier = Modifier.semantics { contentDescription = S.reminderSwitch }.testTag("reminders_switch"))
            } }
            var remDays by remember { mutableStateOf(qapp.prefs.remindAfterDays) }
            Card { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(S.remindDaysSetting, color = t.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SoftButton("+", "remind_days_plus") { remDays = app.qayyid.domain.RemindToday.clampDays(remDays + app.qayyid.domain.RemindToday.STEP_DAYS); qapp.prefs.remindAfterDays = remDays }
                    Text(remDays.toString(), color = t.text, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("remind_days_value"))
                    SoftButton("-", "remind_days_minus") { remDays = app.qayyid.domain.RemindToday.clampDays(remDays - app.qayyid.domain.RemindToday.STEP_DAYS); qapp.prefs.remindAfterDays = remDays }
                }
            } }
            Text(S.languageRow, color = t.textSecondary)
            SectionTitle(S.privacyTitle)
            Card { Text(S.privacyText, color = t.textSecondary, fontSize = 14.sp) }
        }
    }
    editName?.let { cur ->
        QayyidDialog(
            onDismiss = { editName = null }, title = if (isPersonalBook()) P.bookNameEdit else S.shopNameEdit,
            content = {
                OutlinedTextField(cur, { editName = it.take(60); nameBad = false }, label = { Text(if (isPersonalBook()) P.bookName else S.shopName) }, isError = nameBad,
                    supportingText = { if (nameBad) Text(if (cur.isBlank()) S.required else S.shopNameBad) },
                    singleLine = true, modifier = Modifier.fillMaxWidth().testTag("shop_name_field"))
            },
            confirmButton = {
                TextButton(onClick = {
                    val ok = app.qayyid.domain.ShopName.clean(cur)
                    if (ok == null) nameBad = true else onShopName(ok) { editName = null }
                }, modifier = Modifier.testTag("shop_name_save")) { Text(S.save) }
            },
            dismissButton = { TextButton(onClick = { editName = null }) { Text(S.back) } },
        )
    }
    if (pick) {
        QayyidDialog(
            onDismiss = { pick = false; chosen = null }, title = S.countryChange,
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(S.countryWarn, fontSize = 14.sp)
                    S.countries.forEach { (code, label, _) ->
                        Row(Modifier.fillMaxWidth().background(if (chosen == code) t.lavTint else t.surface, RoundedCornerShape(14.dp))
                            .border(1.dp, if (chosen == code) t.navy else t.border, RoundedCornerShape(14.dp)).clickable { chosen = code }.padding(12.dp).testTag("pick_country_$code")) {
                            Text(label, fontWeight = if (chosen == code) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = chosen != null && chosen != country, onClick = { onCountry(chosen!!); pick = false; chosen = null },
                    modifier = Modifier.testTag("country_confirm")) { Text(S.save) }
            },
            dismissButton = { TextButton(onClick = { pick = false; chosen = null }) { Text(S.back) } },
        )
    }
}
