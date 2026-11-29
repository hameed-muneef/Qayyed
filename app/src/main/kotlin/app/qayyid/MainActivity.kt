package app.qayyid

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.qayyid.data.Snapshot
import app.qayyid.data.Store
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import app.qayyid.ui.AddEntryScreen
import app.qayyid.ui.BackupScreen
import app.qayyid.ui.RestoreScreen
import app.qayyid.ui.SoonScreen
import app.qayyid.ui.AddPartyScreen
import app.qayyid.ui.EntryDetailsScreen
import app.qayyid.ui.LocalTokens
import app.qayyid.ui.MainScaffold
import app.qayyid.ui.PartyProfileScreen
import app.qayyid.ui.ProfileScreen
import app.qayyid.ui.QayyidTheme
import app.qayyid.ui.WelcomeScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Route {
    data object Welcome : Route
    data object Profile : Route
    data object Main : Route
    data class Restore(val hasData: Boolean) : Route
    data object Backup : Route
    data object Security : Route
    data object Settings : Route
    data class AddParty(val side: Side) : Route
    data class Party(val id: String, val side: Side) : Route
    data class AddEntry(val debt: Boolean, val partyId: String?, val side: Side) : Route
    data class Details(val entryId: String) : Route
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { QayyidTheme { Box(Modifier.systemBarsPadding().fillMaxSize().background(LocalTokens.current.bg)) { QayyidRoot(application as QayyidApp) } } }
    }
}

@Composable
fun QayyidRoot(app: QayyidApp) {
    val scope = rememberCoroutineScope()
    var store by remember { mutableStateOf<Store?>(null) }
    var snap by remember { mutableStateOf<Snapshot?>(null) }
    var failed by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(0) }
    val stack = remember { mutableStateListOf<Route>() }

    LaunchedEffect(Unit) {
        try {
            val s = withContext(Dispatchers.IO) { app.store() }
            val sn = withContext(Dispatchers.IO) { s.snapshot() }
            store = s; snap = sn
            if (stack.isEmpty()) stack.add(if (sn.business == null) Route.Welcome else Route.Main)
        } catch (e: Exception) { failed = true }
    }

    val s = store
    val sn = snap
    if (failed) { Box(Modifier.fillMaxSize(), Alignment.Center) { Text("تعذر فتح قاعدة البيانات. بياناتك لم تتغير.") }; return }
    if (s == null || sn == null || stack.isEmpty()) { Box(Modifier.fillMaxSize(), Alignment.Center) { Text(S.appName) }; return }

    fun push(r: Route) { stack.add(r) }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun <T> io(work: () -> T, then: (T, Snapshot) -> Unit) {
        scope.launch {
            val (r, fresh) = withContext(Dispatchers.IO) { val r = work(); r to s.snapshot() }
            snap = fresh; then(r, fresh)
        }
    }
    BackHandler(enabled = stack.size > 1) { pop() }

    when (val r = stack.last()) {
        Route.Welcome -> WelcomeScreen({ push(Route.Profile) }, { push(Route.Restore(false)) })
        Route.Profile -> ProfileScreen(
            onDone = { name, country, cur ->
                io({ s.setup(name, country, listOf(cur)) }) { _, _ -> stack.clear(); stack.add(Route.Main) }
            }, onBack = { pop() },
        )
        Route.Main -> MainScaffold(
            tab, { tab = it }, sn,
            onNewDebt = { push(Route.AddEntry(true, null, Side.RECEIVABLE)) },
            onNewPayment = { push(Route.AddEntry(false, null, Side.RECEIVABLE)) },
            onAddParty = { push(Route.AddParty(it)) },
            onParty = { id, side -> push(Route.Party(id, side)) },
            onEntry = { push(Route.Details(it)) },
            onMore = { when (it) { "backup" -> push(Route.Backup); "security" -> push(Route.Security); else -> push(Route.Settings) } },
        )
        Route.Backup -> BackupScreen(app, { push(Route.Restore(true)) }) { pop() }
        is Route.Restore -> RestoreScreen(app, r.hasData, { pop() }) {
            scope.launch {
                val ns = withContext(Dispatchers.IO) { app.store() }
                val fresh = withContext(Dispatchers.IO) { ns.snapshot() }
                store = ns; snap = fresh; tab = 0; stack.clear(); stack.add(Route.Main)
            }
        }
        Route.Security, Route.Settings -> SoonScreen(S.more) // next increment
        is Route.AddParty -> AddPartyScreen(r.side, { name, phone, c, sp ->
            io({ s.addParty(name, phone, c, sp) }) { res, _ ->
                pop()
                if (res is Result.Ok) push(Route.Party(res.value, r.side))
            }
        }, { pop() })
        is Route.Party -> PartyProfileScreen(sn, r.id, r.side,
            onDebt = { push(Route.AddEntry(true, r.id, r.side)) },
            onPayment = { push(Route.AddEntry(false, r.id, r.side)) },
            onEntry = { push(Route.Details(it)) }, onBack = { pop() })
        is Route.AddEntry -> AddEntryScreen(sn, r.debt, r.partyId, r.side,
            save = { pid, side, cur, amt, note, done ->
                io({ if (r.debt) s.addDebt(pid, side, cur, amt, note) else s.addPayment(pid, side, cur, amt, note) }) { res, _ -> done(res) }
            },
            undo = { id, done -> io({ s.cancel(id) }) { res, _ -> done(res) } },
            snapshotNow = { snap ?: sn }, onClose = { pop() })
        is Route.Details -> EntryDetailsScreen(sn, r.entryId,
            onCancelEntry = { id, done -> io({ s.cancel(id) }) { res, _ -> done(res) } }, onBack = { pop() })
    }
}
