package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.NavigationBar
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.R
import app.qayyid.S
import app.qayyid.data.Snapshot
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.domain.LedgerError
import app.qayyid.domain.Result
import app.qayyid.domain.Side

// ---------- first run ----------

@Composable
fun WelcomeScreen(onStart: () -> Unit, onRestore: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxSize().background(t.bg).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // The text part scrolls (large phone fonts, small screens); the Start and restore buttons stay on screen.
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.logo_icon), contentDescription = null, modifier = Modifier.size(112.dp))
                Text(S.appName, color = t.text, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                Text(S.tagline, color = t.textSecondary, fontSize = 16.sp)
                Spacer(Modifier.height(32.dp))
                listOf(S.welcome1, S.welcome2, S.welcome3).forEach {
                    Text("✓  $it", color = t.text, fontSize = 18.sp, modifier = Modifier.padding(vertical = 6.dp))
                }
            }
        }
        BigButton(S.start, "start", onClick = onStart)
        TextButton(onClick = onRestore, modifier = Modifier.testTag("welcome_restore")) { Text(S.restoreFromBackup, color = t.navy, fontSize = 16.sp) }
    }
}

@Composable
fun ProfileScreen(onDone: (name: String, country: String, currency: String, onFail: () -> Unit) -> Unit, onBack: () -> Unit) {
    val t = LocalTokens.current
    var name by remember { mutableStateOf("") }
    var country by remember { mutableStateOf("YE") }
    var showError by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.shopName, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(60); showError = false }, label = { Text(S.shopName) },
                isError = showError, supportingText = { if (showError) Text(S.required) },
                singleLine = true, modifier = Modifier.fillMaxWidth().testTag("shop_name"),
            )
            Text(S.country, fontWeight = FontWeight.SemiBold, color = t.text)
            S.countries.forEach { (code, label, cur) ->
                val sel = code == country
                Row(
                    Modifier.fillMaxWidth().background(if (sel) t.tealTint else t.surface, RoundedCornerShape(14.dp))
                        .border(1.dp, if (sel) t.teal else t.border, RoundedCornerShape(14.dp))
                        .clickable { country = code }.padding(16.dp).testTag("country_$code"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(label, color = t.text, fontSize = 18.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                    Text(S.currencyName(cur), color = t.textSecondary, fontSize = 14.sp)
                }
            }
            Text(S.currencyNote, color = t.textSecondary, fontSize = 14.sp)
        }
        Box(Modifier.padding(16.dp)) {
            BigButton(S.next, "continue", enabled = !busy) {
                if (name.isBlank()) showError = true
                else {
                    busy = true
                    onDone(name.trim(), country, S.countries.first { it.first == country }.third) { busy = false }
                }
            }
        }
    }
}

// ---------- tabs ----------

@Composable
fun MainScaffold(
    tab: Int, onTab: (Int) -> Unit, snap: Snapshot, onNewDebt: () -> Unit, onNewPayment: () -> Unit,
    onAddParty: (Side) -> Unit, onParty: (String, Side) -> Unit, onEntry: (String) -> Unit, onMore: (String) -> Unit,
    onNewTx: () -> Unit = {},
) {
    val t = LocalTokens.current
    // The reminder is on by default, so ask for the Android 13+ notification permission once, when the first person is added (not at first launch).
    val mctx = androidx.compose.ui.platform.LocalContext.current
    val notifAsk = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
    val hasPeople = snap.partiesOf(Side.RECEIVABLE).isNotEmpty()
    androidx.compose.runtime.LaunchedEffect(hasPeople) {
        val q = mctx.applicationContext as app.qayyid.QayyidApp
        if (hasPeople && android.os.Build.VERSION.SDK_INT >= 33 && q.prefs.remindersOn && !q.prefs.sp.getBoolean("notif_asked", false) &&
            androidx.core.content.ContextCompat.checkSelfPermission(mctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            q.prefs.sp.edit().putBoolean("notif_asked", true).apply()
            notifAsk.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        Box(Modifier.weight(1f)) {
            when (tab) {
                0 -> HomeScreen(snap, onNewDebt, onNewPayment, { onAddParty(Side.RECEIVABLE) }, onEntry) { onMore("backup") }
                1 -> PartyListScreen(snap, Side.RECEIVABLE, onAddParty, onParty)
                2 -> PartyListScreen(snap, Side.PAYABLE, onAddParty, onParty)
                3 -> CollectionScreen(snap) { id -> onParty(id, Side.RECEIVABLE) }
                else -> MoreScreen(onMore)
            }
            if (tab in 0..2) androidx.compose.foundation.layout.Box(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                val dd = androidx.compose.ui.platform.LocalDensity.current
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(dd.density, minOf(dd.fontScale, 1.15f))) {
                val fabShape = RoundedCornerShape(24.dp)
                androidx.compose.material3.Button(
                    onClick = onNewTx, shape = fabShape,
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = t.onNavy),
                    elevation = androidx.compose.material3.ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier.height(44.dp).shadow(8.dp, fabShape, ambientColor = Color(0x556B17CD), spotColor = Color(0x666B17CD))
                        .background(androidx.compose.ui.graphics.Brush.horizontalGradient(if (t.isDark) listOf(Color(0xFFC3A8FF), Color(0xFF9DB6FF)) else listOf(Color(0xFF7A2BE0), Color(0xFF4F25CF))), fabShape)
                        .testTag("new_tx"), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
                ) { Text(S.newTx, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold) }
                }
            }
        }
        // The bottom bar keeps text at most 1.15x so five labels fit; the rest of the screen follows the phone's font size.
        val d = androidx.compose.ui.platform.LocalDensity.current
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, minOf(d.fontScale, 1.15f))) {
        NavigationBar(containerColor = t.surface.copy(alpha = 0.94f), tonalElevation = 0.dp, modifier = Modifier.height(68.dp).drawBehind { drawLine(t.border, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(size.width, 0f), 1.dp.toPx()) }) {
            listOf(S.home to "home", S.customers to "users", S.suppliers to "truck", S.collection to "bell", S.more to "more").forEachIndexed { i, (label, glyph) ->
                NavigationBarItem(
                    selected = tab == i, onClick = { onTab(i) },
                    icon = { NavGlyph(glyph, if (tab == i) t.navy else t.textSecondary, tab == i) }, label = { Text(label, fontSize = 11.sp, maxLines = 1, fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Medium) },
                    colors = androidx.compose.material3.NavigationBarItemDefaults.colors(selectedTextColor = t.navy, unselectedTextColor = t.textSecondary, indicatorColor = t.lavTint),
                    modifier = Modifier.testTag("tab_$i"),
                )
            }
        }
        }
    }
}

@Composable
fun MoreScreen(onOpen: (String) -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxSize()) {
        TopBar(S.more, null)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("backup" to S.backupTitle, "rates" to S.ratesTitle, "license" to S.licenseTitle, "security" to S.security, "settings" to S.settings, "about" to S.aboutTitle).forEach { (id, label) ->
                Row(
                    Modifier.fillMaxWidth().softCard(t).clickable { onOpen(id) }.padding(horizontal = 16.dp, vertical = 14.dp).testTag("menu_$id"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(38.dp).background(t.lavTint, androidx.compose.foundation.shape.CircleShape).border(1.dp, t.navy.copy(alpha = 0.14f), androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                        NavGlyph(id, t.navy, false)
                    }
                    Text(label, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("‹", color = t.textSecondary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun SoonScreen(title: String) {
    Column(Modifier.fillMaxSize()) {
        TopBar(title, null)
        EmptyState("${S.comingSoon}. ${S.notDone}.", null, "none") {}
    }
}

@Composable
fun HomeScreen(snap: Snapshot, onNewDebt: () -> Unit, onNewPayment: () -> Unit, onAddFirst: () -> Unit, onEntry: (String) -> Unit, onBackup: () -> Unit = {}) {
    val t = LocalTokens.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val lastBackup = (ctx.applicationContext as? app.qayyid.QayyidApp)?.let { app.qayyid.data.BackupController(it).lastBackupAt } ?: 0L // read every time: a backup does not change the snapshot
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(S.hello, color = t.textSecondary, fontSize = 12.sp)
                Text(snap.business?.name ?: S.appName, color = t.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            }
            IconBadge((snap.business?.name ?: S.appName).take(1), t.blueTint, t.blue, 38)
        }
        if (snap.isEmptyShop) { // a supplier-only or archived-only shop has data: show Home, not "add your first customer"
            EmptyState(S.emptyHome, S.addFirstCustomer, "add_first", onAddFirst)
            return@Column
        }
        val today = app.qayyid.data.LocalClock.today()
        val monthStart = today.withDayOfMonth(1).toString()
        val prefs = (ctx.applicationContext as? app.qayyid.QayyidApp)?.prefs
        val rawCurs = snap.activeCurrencies()
        val baseCur = prefs?.let { baseCurrency(snap, it) }
        val curs = if (baseCur != null && baseCur in rawCurs) listOf(baseCur) + rawCurs.filter { it != baseCur } else rawCurs
        // With a very large phone font two cards side by side would clip the amounts: stack them instead.
        val stack = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
        val rec = snap.totals(Side.RECEIVABLE)
        val pay = snap.totals(Side.PAYABLE)
        LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 4.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (curs.isNotEmpty()) item {
                val net = curs.map { c -> c to (rec.firstOrNull { it.first == c }?.second ?: 0L) - (pay.firstOrNull { it.first == c }?.second ?: 0L) }
                val c0 = curs.first()
                val r0 = (rec.firstOrNull { it.first == c0 }?.second ?: 0L).coerceAtLeast(0L)
                val p0 = (pay.firstOrNull { it.first == c0 }?.second ?: 0L).coerceAtLeast(0L)
                Column(Modifier.fillMaxWidth().testTag("card_net")
                    .then(if (t.isDark) Modifier else Modifier.shadow(4.dp, RoundedCornerShape(16.dp), ambientColor = Color(0x206B17CD), spotColor = Color(0x286B17CD)))
                    .background(androidx.compose.ui.graphics.Brush.linearGradient(if (t.isDark) listOf(Color(0xFF0C2B66), Color(0xFF0E5A66)) else listOf(Color(0xFFEBE3FC), Color(0xFFDDE8FE))), RoundedCornerShape(16.dp))
                    .border(1.dp, if (t.isDark) Color(0x332DD4BF) else Color(0xFFE2DAF6), RoundedCornerShape(16.dp))
                    .padding(horizontal = 20.dp, vertical = 18.dp)) {
                    Text(S.netLabel, color = if (t.isDark) Color(0xFFC9D6F2) else t.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    net.forEachIndexed { i, (c, v) ->
                        if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f) {
                            // Very large system text: the amount gets the whole line and the currency name goes under it, so a 14-digit amount is not squeezed.
                            Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                                FitAmountText(formatMinor(v), if (v < 0) t.rust else t.teal, if (i == 0) 34f else 15f, FontWeight.ExtraBold, Modifier.fillMaxWidth())
                                Text(S.currencyName(c), color = if (t.isDark) Color(0xFFC9D6F2) else t.textSecondary, fontSize = 11.sp, maxLines = 1, softWrap = false)
                            }
                        } else
                        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                            FitAmountText(formatMinor(v), if (v < 0) t.rust else t.teal, if (i == 0) 34f else 15f, FontWeight.ExtraBold, Modifier.weight(1f, fill = false))
                            Text(S.currencyName(c), color = if (t.isDark) Color(0xFFC9D6F2) else t.textSecondary, fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    if (r0 + p0 > 0) {
                        val share = r0.toFloat() / (r0 + p0)
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth().height(6.dp).background(if (t.isDark) Color(0xFFF4A28C) else Color(0xFFF0B3A2), RoundedCornerShape(3.dp)).testTag("split_bar")) {
                            Box(Modifier.weight(share.coerceIn(0.02f, 0.98f)).fillMaxHeight().background(if (t.isDark) Color(0xFF4FD1BF) else Color(0xFF8FCFB4), RoundedCornerShape(3.dp)))
                            Spacer(Modifier.weight((1f - share).coerceIn(0.02f, 0.98f)))
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(S.splitOwedToMe + " " + isolate((share * 100).toInt().toString() + "%"), color = if (t.isDark) Color(0xFFC9D6F2) else t.textSecondary, fontSize = 11.sp)
                            Text(S.splitIOwe + " " + isolate((100 - (share * 100).toInt()).toString() + "%"), color = if (t.isDark) Color(0xFFC9D6F2) else t.textSecondary, fontSize = 11.sp)
                        }
                    }
                }
            }
            item {
                Pair2(stack) { m ->
                    SummaryCard(S.totalCustomerDebt, rec, t.teal, t.tealTint, m.testTag("card_receivable"), glyph = "↓")
                    SummaryCard(S.totalSupplierDebt, pay, t.rust, t.rustTint, m.testTag("card_payable"), glyph = "↑")
                }
            }
            item {
                val coll = curs.map { c -> c to snap.flow("PAYMENT", Side.RECEIVABLE, c, monthStart, today.toString()) } // upper bound: future-dated entries are not this month
                val buy = curs.map { c -> c to snap.flow("DEBT", Side.PAYABLE, c, monthStart, today.toString()) }
                Pair2(stack) { m ->
                    SummaryCard(S.collectedMonth, coll, t.blue, t.blueTint, m, glyph = "✓", lineTag = { "stat_collected_$it" })
                    SummaryCard(S.purchasesMonth, buy, t.lav, t.lavTint, m, glyph = "▣", lineTag = { "stat_purchases_$it" })
                }
            }
            if (curs.size >= 2) item { EstimateCard(snap, curs, rec, pay) }
            curs.forEach { c -> item(key = "aging_$c") { AgingCard(snap, c, today, curs.size > 1) } }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(0.8f).softCard(t).padding(14.dp).testTag("stat_customers")) {
                        Text(S.customersWithDebt, color = t.textSecondary, fontSize = 11.sp)
                        Text(snap.customersWithBalance().toString(), color = t.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(S.suppliersWithDebt, color = t.textSecondary, fontSize = 11.sp)
                        Text(snap.suppliersWithBalance().toString(), color = t.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("stat_suppliers"))
                    }
                    Box(Modifier.weight(1.2f)) { WeekChart(snap, curs.first(), today, curs.size > 1) }
                }
            }
            item { BackupStatus(lastBackup, onBackup) }
        }
    }
}

/** Two cards side by side, or one under the other when [stack]. The content gets the modifier it must use. */
@Composable
private fun Pair2(stack: Boolean, content: @Composable (Modifier) -> Unit) {
    if (stack) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) { content(Modifier) }
    else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) { content(Modifier.weight(1f)) }
}

/** Debt age instead of "overdue" (owner, Telegram 33059627): no due dates; how long money has been owed. */
@Composable
fun AgingCard(snap: Snapshot, currency: String, today: java.time.LocalDate, showCurrency: Boolean) {
    val t = LocalTokens.current
    val b = androidx.compose.runtime.remember(snap, currency, today) { snap.aging(Side.RECEIVABLE, currency, today) }
    val labels = listOf(S.age0, S.age1, S.age2, S.age3)
    val shades = listOf(Color(0xFFF3D98A), Color(0xFFEBBF64), Color(0xFFE0A04A), Color(0xFFC9783E))
    val total = b.sum()
    Column(Modifier.fillMaxWidth().testTag("aging_card").softCard(t).padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(S.agingTitle + if (showCurrency) " · " + S.currencyName(currency) else "", color = t.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        if (total == 0L) Text(S.allSettled, color = t.textSecondary, fontSize = 12.sp)
        else {
            Row(Modifier.fillMaxWidth().height(9.dp).background(t.border.copy(alpha = 0.45f), RoundedCornerShape(99.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                b.forEachIndexed { i, v -> if (v > 0) Box(Modifier.weight(v.toFloat() / total).fillMaxHeight().background(shades[i], RoundedCornerShape(99.dp))) }
            }
            Spacer(Modifier.height(8.dp))
            // With a large phone font four narrow columns would cut the labels and amounts: list the four ages one under the other instead.
            val stackAges = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
            if (stackAges) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                b.forEachIndexed { i, v ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(7.dp).background(shades[i], androidx.compose.foundation.shape.CircleShape))
                            Text(labels[i], color = t.textSecondary, fontSize = 11.sp)
                        }
                        FitAmountText(formatMinor(v), if (i == 3 && v > 0) t.rust else t.text, 12f, FontWeight.Bold, Modifier.testTag("aging_$i"))
                    }
                }
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                b.forEachIndexed { i, v ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.size(6.dp).background(shades[i], androidx.compose.foundation.shape.CircleShape))
                            Text(labels[i], color = t.textSecondary, fontSize = 9.sp, maxLines = 1)
                        }
                        FitAmountText(formatMinor(v), if (i == 3 && v > 0) t.rust else t.text, 11f, FontWeight.Bold, Modifier.testTag("aging_$i"))
                    }
                }
            }
        }
    }
}

@Composable
fun StatTile(label: String, value: String, accent: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    val t = LocalTokens.current
    Column(modifier.background(t.surface, RoundedCornerShape(14.dp)).border(1.dp, t.border, RoundedCornerShape(14.dp)).padding(12.dp)) {
        Text(label, color = t.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(value, color = accent, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

/** Seven days, two bars per day: money received (teal) and new debt given (navy), one currency. */
@Composable
fun WeekChart(snap: Snapshot, currency: String, today: java.time.LocalDate, showCurrency: Boolean) {
    val t = LocalTokens.current
    val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
    val got = days.map { snap.flow("PAYMENT", Side.RECEIVABLE, currency, it.toString(), it.toString()) }
    val gave = days.map { snap.flow("DEBT", Side.RECEIVABLE, currency, it.toString(), it.toString()) }
    val max = (got + gave).max()
    Card(Modifier.testTag("week_chart")) {
        Column {
            Text(S.weekTitle + if (showCurrency) " · " + S.currencyName(currency) else "", color = t.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Legend(S.weekCollected, t.teal); Legend(S.weekNewDebt, t.blue)
            }
            Spacer(Modifier.height(8.dp))
            if (max == 0L) Text(S.weekEmpty, color = t.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
            else Row(
                Modifier.fillMaxWidth().height(64.dp).drawBehind {
                    drawLine(t.border, androidx.compose.ui.geometry.Offset(0f, size.height - 14.dp.toPx()), androidx.compose.ui.geometry.Offset(size.width, size.height - 14.dp.toPx()), 1.dp.toPx())
                },
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom,
            ) {
                days.forEachIndexed { i, d ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom, modifier = Modifier.fillMaxHeight()) {
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                            Bar(got[i], max, t.teal); Bar(gave[i], max, t.blue)
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(S.dayLetters[d.dayOfWeek.value - 1].toString(), color = t.textSecondary, fontSize = 9.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Legend(text: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).background(color, RoundedCornerShape(3.dp)))
        Spacer(Modifier.width(5.dp))
        Text(text, color = LocalTokens.current.textSecondary, fontSize = 10.sp)
    }
}

@Composable
private fun Bar(v: Long, max: Long, color: androidx.compose.ui.graphics.Color) {
    Box(Modifier.width(7.dp).fillMaxHeight(if (v <= 0) 0.03f else (v.toFloat() / max).coerceIn(0.08f, 1f)).background(color, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
}

@Composable
fun BackupStatus(lastAt: Long, onBackup: () -> Unit) {
    val t = LocalTokens.current
    val days = if (lastAt == 0L) -1L else (System.currentTimeMillis() - lastAt) / 86_400_000L
    val bad = lastAt == 0L || days >= 7 // 7 days is my assumption, not an owner decision
    val text = when {
        lastAt == 0L -> S.backupNever
        else -> S.backupOk + ": " + isolate(java.time.Instant.ofEpochMilli(lastAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()) + if (bad) " · " + S.backupStale else ""
    }
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().background(if (bad) t.amberTint else t.surface, shape)
            .border(1.dp, if (bad) t.amber.copy(alpha = 0.55f) else t.border, shape).clickable(onClick = onBackup).padding(14.dp).testTag("home_backup"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(34.dp).background(if (bad) t.surface.copy(alpha = 0.7f) else t.lavTint, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
            NavGlyph("backup", if (bad) t.amber else t.navy, false)
        }
        Text(text, color = if (bad) t.amber else t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(S.backupAction + " ‹", color = t.navy, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun EntryRow(snap: Snapshot, e: LedgerEntryEntity, showParty: Boolean, onClick: () -> Unit) {
    val t = LocalTokens.current
    val cancelled = e.id in snap.reversedIds
    val customer = e.side == "RECEIVABLE"
    val word = when (e.type) { "DEBT" -> S.debtWord(customer); "PAYMENT" -> S.paymentWord(customer); else -> S.reversal }
    val color = when {
        cancelled -> t.textSecondary
        e.type == "REVERSAL" -> t.amber
        e.type == "PAYMENT" -> if (customer) t.teal else t.rust
        else -> if (customer) t.teal else t.rust
    }
    val (glyph, tint) = when {
        e.type == "REVERSAL" -> "↺" to t.amberTint
        e.type == "PAYMENT" -> (if (customer) "↓" else "↑") to (if (customer) t.tealTint else t.rustTint)
        else -> "＋" to (if (customer) t.tealTint else t.rustTint)
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp).testTag("entry_${e.reference}"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        IconBadge(glyph, tint, color, 30)
        Column(Modifier.weight(1f)) {
            val who = if (showParty) snap.party(e.partyId)?.name ?: "" else ""
            Text(if (who.isNotEmpty()) "$word · $who" else word, color = t.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(buildString { append(isolate(e.entryDate)); if (cancelled) append("  ·  ${S.cancelled}") }, color = t.textSecondary, fontSize = 11.sp)
        }
        Text(
            formatMoney(e.effectMinor, e.currency, signed = true),
            color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            textDecoration = if (cancelled) TextDecoration.LineThrough else null,
        )
    }
}

@Composable
fun PartyListScreen(snap: Snapshot, side: Side, onAdd: (Side) -> Unit, onParty: (String, Side) -> Unit) {
    val t = LocalTokens.current
    val customers = side == Side.RECEIVABLE
    var query by remember { mutableStateOf("") }
    val all = snap.partiesOf(side)
    val shown = all.filter { app.qayyid.domain.PersonSearch.matches(it.name, it.phone, query) }
    Column(Modifier.fillMaxSize()) {
        TopBar(if (customers) S.customers else S.suppliers, null)
        if (all.isEmpty()) {
            EmptyState(if (customers) S.emptyCustomers else S.emptySuppliers, if (customers) S.newCustomer else S.newSupplier, "add_party") { onAdd(side) }
            return@Column
        }
        OutlinedTextField(query, { query = it }, placeholder = { Text(S.search, color = t.textSecondary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }, singleLine = true,
            leadingIcon = { SearchGlyph(t.textSecondary) }, shape = RoundedCornerShape(16.dp),
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                focusedBorderColor = t.navy, unfocusedBorderColor = t.border, focusedContainerColor = t.surface, unfocusedContainerColor = t.surface),
            modifier = Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 4.dp).testTag("search"))
        val bigText = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f
        LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp, 8.dp, 20.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(shown, key = { it.id }) { p ->
                val accent = if (customers) t.teal else t.rust
                @Composable fun nameBlock(m: Modifier) = Column(m, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(p.name, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = if (bigText) 2 else 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    p.phone?.let { Text(isolate(it), color = t.textSecondary, fontSize = 12.sp) }
                }
                // One plain amount per currency, never summed: green = owed to the merchant, terracotta = the merchant owes.
                @Composable fun amounts() = Column(if (bigText) Modifier.fillMaxWidth() else Modifier, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val bal = snap.balances(p.id, side).filter { it.second != 0L }
                    if (bal.isEmpty()) Text(S.settled, color = t.textSecondary, fontSize = 13.sp)
                    // At very large text the whole line is the amount's: it shrinks to fit instead of being cut (a 14-digit amount lost its decimals).
                    bal.forEach { (c, v) -> if (bigText) FitAmountText(formatMoney(v, c), accent, 17f, FontWeight.ExtraBold, Modifier.fillMaxWidth())
                        else Text(formatMoney(v, c), color = accent, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")) }
                }
                if (bigText) {
                    // Very large system text: name and amounts do not fit side by side (the name was squeezed to nothing), so the amounts go under the name.
                    Column(Modifier.fillMaxWidth().softCard(t, 20).clickable { onParty(p.id, side) }.padding(horizontal = 16.dp, vertical = 14.dp).testTag("party_${p.name}"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(p.name.take(1), if (customers) t.tealTint else t.lavTint, if (customers) t.teal else t.lav, 44)
                            nameBlock(Modifier.weight(1f))
                            Text("‹", color = t.textSecondary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        }
                        amounts()
                    }
                } else Row(
                    Modifier.fillMaxWidth().softCard(t, 20).clickable { onParty(p.id, side) }
                        .padding(horizontal = 16.dp, vertical = 14.dp).testTag("party_${p.name}"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconBadge(p.name.take(1), if (customers) t.tealTint else t.lavTint, if (customers) t.teal else t.lav, 44)
                    nameBlock(Modifier.weight(1f))
                    amounts()
                    Text("‹", color = t.textSecondary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
            // Very large system text: a fixed button would leave the list almost no room, so the button scrolls with the list instead.
            if (bigText) item { Box(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 72.dp)) { BigButton(if (customers) S.newCustomer else S.newSupplier, "add_party", Modifier.fillMaxWidth()) { onAdd(side) } } }
        }
        if (!bigText) Box(Modifier.fillMaxWidth().padding(20.dp, 4.dp, 20.dp, 84.dp)) { // 84dp bottom: clears the floating "new transaction" button
            BigButton(if (customers) S.newCustomer else S.newSupplier, "add_party", Modifier.fillMaxWidth()) { onAdd(side) }
        }
    }
}

/** Small rounded label: balance chips, status chips. Colour pairs are the AA pairs of the palette (text on its own tint). */
@Composable
private fun Pill(text: String, fg: Color, bg: Color, outlined: Boolean = false) {
    val t = LocalTokens.current
    val shape = RoundedCornerShape(50)
    Text(text, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier.background(bg, shape).then(if (outlined) Modifier.border(1.dp, t.textSecondary, shape) else Modifier).padding(horizontal = 10.dp, vertical = 3.dp))
}

// ---------- party ----------

@Composable
fun AddPartyScreen(side: Side, prefillPhone: String? = null, onSave: (String, String?, Boolean, Boolean, onFail: () -> Unit) -> Unit, onBack: () -> Unit) {
    val t = LocalTokens.current
    val customers = side == Side.RECEIVABLE
    var name by remember { mutableStateOf("") }
    var phone by remember(prefillPhone) { mutableStateOf(prefillPhone ?: "") }
    var both by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(if (customers) S.newCustomer.removePrefix("+ ") else S.newSupplier.removePrefix("+ "), onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(name, { name = it; err = false }, label = { Text(S.name) }, isError = err,
                supportingText = { if (err) Text(S.required) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("party_name"))
            OutlinedTextField(phone, { phone = it }, label = { Text(S.phone) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("party_phone"))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (customers) S.alsoSupplier else S.alsoCustomer, color = t.text, fontSize = 16.sp)
                Switch(both, { both = it }, colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = t.teal, checkedThumbColor = t.onTeal, uncheckedTrackColor = t.border, uncheckedThumbColor = t.textSecondary, uncheckedBorderColor = t.textSecondary),
                    modifier = Modifier.semantics { contentDescription = if (customers) S.alsoSupplier else S.alsoCustomer })
            }
        }
        Box(Modifier.padding(16.dp)) {
            BigButton(S.save, "save", enabled = !busy) {
                if (name.isBlank()) err = true else {
                    busy = true
                    onSave(name, phone.ifBlank { null }, customers || both, !customers || both) { busy = false }
                }
            }
        }
    }
}

@Composable
fun PartyProfileScreen(snap: Snapshot, partyId: String, side: Side, onDebt: () -> Unit, onPayment: () -> Unit, onEntry: (String) -> Unit, onBack: () -> Unit) {
    val t = LocalTokens.current
    val p = snap.party(partyId)
    val customers = side == Side.RECEIVABLE
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(p?.name ?: "", onBack)
        if (p == null) return@Column
        LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                val accent = if (customers) t.teal else t.rust
                val heroShape = RoundedCornerShape(24.dp)
                Column(Modifier.fillMaxWidth()
                    .then(if (t.isDark) Modifier else Modifier.shadow(4.dp, heroShape, ambientColor = Color(0x206B17CD), spotColor = Color(0x286B17CD)))
                    .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(if (customers) t.tealTint else t.rustTint, t.surface)), heroShape)
                    .border(1.dp, t.border, heroShape).padding(20.dp),
                    horizontalAlignment = Alignment.Start) {
                    p.phone?.let { ph -> Text(isolate(ph), color = t.textSecondary, fontSize = 12.sp); Spacer(Modifier.height(8.dp)) }
                    Text(S.remainingWord(customers), color = t.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Column(Modifier.testTag("profile_balance").semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val bal = snap.balances(p.id, side)
                        if (bal.isEmpty()) Text(formatMinor(0), color = accent, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
                        bal.forEach { (c, v) ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FitAmountText(formatMinor(v), accent, 34f, FontWeight.ExtraBold, Modifier.weight(1f, fill = false))
                                Text(S.currencyName(c), color = accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, modifier = Modifier.padding(bottom = 6.dp))
                            }
                        }
                    }
                }
            }
            if (customers) {
                val repCurs = snap.balances(p.id, side).map { it.first }
                if (repCurs.isNotEmpty()) item {
                    var info by remember { mutableStateOf(false) }
                    if (info) RepaymentInfoDialog { info = false }
                    Column(Modifier.fillMaxWidth().background(t.surface, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val todayR = java.time.LocalDate.now()
                        for (c in repCurs) {
                            if (repCurs.size > 1) Text(S.currencyName(c), color = t.textSecondary, fontSize = 12.sp)
                            RepaymentProfileBlock(snap.repayment(p.id, c, todayR), c) { info = true }
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigButton(S.debtWord(customers), "profile_debt", Modifier.weight(1f), color = if (customers) t.navy else t.rust, onColor = Color.White, onClick = onDebt)
                    BigButton(S.paymentWord(customers), "profile_payment", Modifier.weight(1f), color = t.blueTint, onColor = t.blue, onClick = onPayment)
                }
            }
            item {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                var msg by remember { mutableStateOf<String?>(null) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftButton(S.callWord, "profile_call", Modifier.weight(1f)) {
                        val n = p.phone?.let { app.qayyid.domain.Phone.dialable(it) }
                        if (n == null) msg = S.noPhone else runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:$n"))) }.onFailure { msg = S.noPhone }
                    }
                    SoftButton(S.whatsappWord, "profile_whatsapp", Modifier.weight(1f)) {
                        val n = p.phone?.let { app.qayyid.domain.Phone.international(it, snap.business?.country) }
                        if (n == null) msg = S.noPhone else runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://wa.me/$n"))) }.onFailure { msg = S.noWhatsapp }
                    }
                }
                val side = if (customers) Side.RECEIVABLE else Side.PAYABLE
                var pending by remember { mutableStateOf<app.qayyid.data.StatementFile?>(null) }
                var stmtBusy by remember { mutableStateOf(false) } // a double tap must not start two builds and two save dialogs
                val stmtScope = androidx.compose.runtime.rememberCoroutineScope() // the files are built off the main thread
                fun saveToUri(uri: android.net.Uri?, f: app.qayyid.data.StatementFile?) {
                    if (uri == null || f == null) return
                    stmtScope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(f.bytes) } ?: error("no stream") }.isSuccess
                        }
                        msg = if (ok) S.statementSaved else S.statementFailed
                    }
                }
                val saver = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/csv")) { uri: android.net.Uri? ->
                    val f = pending; pending = null; saveToUri(uri, f)
                }
                val pdfSaver = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/pdf")) { uri: android.net.Uri? ->
                    val f = pending; pending = null; saveToUri(uri, f)
                }
                val xlsxSaver = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { uri: android.net.Uri? ->
                    val f = pending; pending = null; saveToUri(uri, f)
                }
                // Statement period (blank = whole history). A bad date or a reversed range turns the field red and exports do nothing.
                var pFrom by remember { mutableStateOf("") }
                var pTo by remember { mutableStateOf("") }
                val todayIso = app.qayyid.data.LocalClock.today().toString()
                fun periodOutcome(cur: String?): app.qayyid.domain.StatementPeriod.Outcome {
                    val dates = snap.entries.filter { it.partyId == p.id && it.side == side.name && (cur == null || it.currency == cur) }.map { it.entryDate }
                    return app.qayyid.domain.StatementPeriod.resolved(pFrom, pTo, dates + todayIso, todayIso) // a blank end means up to today
                }
                val chosen = pFrom.isNotBlank() || pTo.isNotBlank()
                val periodBad = chosen && periodOutcome(null) is app.qayyid.domain.StatementPeriod.Outcome.Bad
                val fromBad = periodBad && pFrom.isNotBlank() && !app.qayyid.domain.IsoDate.isValid(pFrom)
                val toBad = periodBad && pTo.isNotBlank() && !app.qayyid.domain.IsoDate.isValid(pTo)
                // null = whole history (files unchanged); Bad = do nothing
                fun periodFor(cur: String): Pair<Boolean, app.qayyid.domain.StatementPeriod.Period?> {
                    if (!chosen) return true to null
                    val o = periodOutcome(cur)
                    return if (o is app.qayyid.domain.StatementPeriod.Outcome.Ok) true to o.period else false to null
                }
                val curs = snap.balances(p.id, side).map { it.first }
                var pickingPeriod by remember { mutableStateOf<String?>(null) }
                // Share a statement by WhatsApp (explicit tap; the user picks the chat in the share sheet and presses send). A hint names the person.
                var shareCur by remember { mutableStateOf<String?>(null) }
                val waNumber = p.phone?.let { app.qayyid.domain.Phone.international(it, snap.business?.country) }
                val warnedKey = "share_warned"
                val sharePrefs = (ctx.applicationContext as app.qayyid.QayyidApp).prefs.sp
                shareCur?.let { cur ->
                    val first = !sharePrefs.getBoolean(warnedKey, false)
                    QayyidDialog(onDismiss = { shareCur = null }, title = if (first) S.shareWarnTitle else S.shareStatementWhatsapp,
                        confirmButton = {
                            TextButton(onClick = {
                                shareCur = null
                                val (okP, per) = periodFor(cur)
                                if (okP) sharePrefs.edit().putBoolean(warnedKey, true).apply() else msg = if (fromBad || toBad) S.dateInvalid + " " + isolate("2026-01-31") else S.dateReversed
                                if (!stmtBusy && okP) stmtScope.launch { stmtBusy = true; try {
                                    val f = withContext(Dispatchers.Default) { app.qayyid.data.StatementPdf.file(snap, p.id, side, cur, todayIso, per) }
                                    val text = if (customers) S.customerShareText(p.name) else S.supplierShareText(p.name)
                                    if (f == null) { msg = S.whatsappShareFailed } else {
                                        try { app.qayyid.data.ShareStatement.startWhatsapp(ctx, f, text) }
                                        catch (_: android.content.ActivityNotFoundException) { msg = S.noWhatsappShare }
                                        catch (_: Exception) { msg = S.whatsappShareFailed }
                                    }
                                } finally { stmtBusy = false } }
                            }, modifier = Modifier.testTag("share_confirm")) { Text(S.shareStatementWhatsapp) }
                        },
                        dismissButton = { TextButton(onClick = { shareCur = null }) { Text(S.baseChangeCancel) } }) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (first) Text(S.shareWarnText)
                            Text(S.shareHint(p.name, waNumber?.let { isolate("+$it") } ?: S.noPhone), modifier = Modifier.testTag("share_hint"))
                        }
                    }
                }
                pickingPeriod?.let { which ->
                    val currentIso = if (which == "from") pFrom else pTo
                    PeriodDatePickerDialog(
                        initialIso = currentIso,
                        onSelect = { iso ->
                            if (which == "from") pFrom = iso else pTo = iso
                            pickingPeriod = null
                        },
                        onClear = if (currentIso.isNotBlank()) ({
                            if (which == "from") pFrom = "" else pTo = ""
                            pickingPeriod = null
                        }) else null,
                        onDismiss = { pickingPeriod = null },
                    )
                }
                if (curs.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(top = 10.dp).softCard(t, 20).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(S.statementWord, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(S.statementPeriodHint, color = t.textSecondary, fontSize = 12.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PeriodDateField(
                        label = S.periodFromLabel,
                        value = pFrom,
                        isError = fromBad || (periodBad && !toBad),
                        supportingText = { if (fromBad) Text(S.dateInvalid + " " + isolate("2026-01-31"), modifier = Modifier.testTag("period_from_msg")) },
                        tag = "period_from",
                        modifier = Modifier.weight(1f),
                        onOpenPicker = { pickingPeriod = "from" },
                        onClear = { pFrom = "" },
                    )
                    PeriodDateField(
                        label = S.periodToLabel,
                        value = pTo,
                        isError = toBad || (periodBad && !fromBad),
                        supportingText = {
                            if (toBad) Text(S.dateInvalid + " " + isolate("2026-01-31"), modifier = Modifier.testTag("period_to_msg"))
                            else if (periodBad && !fromBad) Text(S.dateReversed, modifier = Modifier.testTag("period_range_msg"))
                        },
                        tag = "period_to",
                        modifier = Modifier.weight(1f),
                        onOpenPicker = { pickingPeriod = "to" },
                        onClear = { pTo = "" },
                    )
                }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (cur in curs) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (curs.size > 1) Text(S.currencyName(cur), color = t.textSecondary, fontSize = 12.sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SoftButton(S.statementCsvWord, "profile_statement_" + cur, Modifier.weight(1f)) {
                            val (okP, per) = periodFor(cur)
                            if (!stmtBusy) stmtScope.launch { stmtBusy = true; try { val f = if (okP) withContext(Dispatchers.Default) { app.qayyid.data.StatementExport.csv(snap, p.id, side, cur, todayIso, per) } else null
                                if (f != null) { pending = f; saver.launch(f.fileName) } } finally { stmtBusy = false } }
                        }
                        SoftButton(S.statementPdfWord, "profile_pdf_" + cur, Modifier.weight(1f)) {
                            val (okP, per) = periodFor(cur)
                            if (!stmtBusy) stmtScope.launch { stmtBusy = true; try { val f = if (okP) withContext(Dispatchers.Default) { app.qayyid.data.StatementPdf.file(snap, p.id, side, cur, todayIso, per) } else null
                                if (f != null) { pending = f; pdfSaver.launch(f.fileName) } } finally { stmtBusy = false } }
                        }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SoftButton(S.statementXlsxWord, "profile_xlsx_" + cur, Modifier.weight(1f)) {
                            if (!app.qayyid.data.Entitlement.pro) msg = S.excelNeedsPro else {
                                val (okP, per) = periodFor(cur)
                                if (!stmtBusy) stmtScope.launch { stmtBusy = true; try { val f = if (okP) withContext(Dispatchers.Default) { app.qayyid.data.StatementExport.xlsx(snap, p.id, side, cur, todayIso, per) } else null
                                    if (f != null) { pending = f; xlsxSaver.launch(f.fileName) } } finally { stmtBusy = false } }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SoftButton(S.shareStatementWhatsapp, "profile_share_wa_" + cur, Modifier.weight(1f)) { if (waNumber == null) msg = S.noPhone else shareCur = cur }
                            val bal = snap.balances(p.id, side).firstOrNull { it.first == cur }?.second ?: 0L
                            if (customers && bal > 0L) SoftButton(S.reminderWhatsapp, "profile_remind_wa_" + cur, Modifier.weight(1f)) {
                                if (waNumber == null) msg = S.noPhone else {
                                    val amount = formatMinor(bal).filter { it != '\u2066' && it != '\u2069' }
                                    val link = app.qayyid.domain.Phone.whatsappLink(waNumber, S.customerReminderText(p.name, amount, S.currencyShort(cur)))
                                    runCatching { app.qayyid.data.ShareStatement.openWhatsappLink(ctx, link) }
                                        .onSuccess { (ctx.applicationContext as app.qayyid.QayyidApp).prefs.setLastWhatsappReminder(p.id + "|" + cur, todayIso) }
                                        .onFailure { msg = S.noWhatsapp }
                                }
                            }
                        }
                    }
                }
                }
                }
                msg?.let { Text(it, color = if (it == S.statementSaved) t.teal else t.rust, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp).testTag("profile_msg")) }
            }
            item { Text(S.log, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            // One lazy item per entry (keyed), so a customer with thousands of entries composes only the visible rows.
            // Entries come newest first by entryDate; a small month heading (yyyy-MM, Western digits) opens each month.
            val log = snap.entriesOf(p.id, side).sortedByDescending { it.entryDate }
            var lastMonth = ""
            val seenMonths = HashSet<String>()
            log.forEachIndexed { idx, e ->
                val month = e.entryDate.take(7)
                if (month != lastMonth) {
                    lastMonth = month
                    val monthKey = if (seenMonths.add(month)) "month_$month" else "month_${idx}_$month"
                    item(key = monthKey) { Text(isolate(month), color = t.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp, start = 4.dp)) }
                }
                item(key = e.id) { TimelineRow(snap, e) { onEntry(e.id) } }
            }
        }
    }
}

/** One entry on a profile: wording, date, an outlined tag for a cancelled entry, signed amount (struck through when cancelled). The row keeps the entry_<reference> tag. */
@Composable
private fun TimelineRow(snap: Snapshot, e: LedgerEntryEntity, onClick: () -> Unit) {
    val t = LocalTokens.current
    val cancelled = e.id in snap.reversedIds
    val customer = e.side == "RECEIVABLE"
    val word = when (e.type) { "DEBT" -> S.debtWord(customer); "PAYMENT" -> S.paymentWord(customer); else -> S.reversal }
    val color = when { cancelled -> t.textSecondary; e.type == "REVERSAL" -> t.amber; else -> if (customer) t.teal else t.rust }
    Row(
        Modifier.fillMaxWidth().softCard(t, 16).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp).testTag("entry_${e.reference}"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(word, color = if (cancelled) t.textSecondary else t.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                if (cancelled) Pill(S.cancelled, t.textSecondary, Color.Transparent, outlined = true)
            }
            Text(isolate(e.entryDate), color = t.textSecondary, fontSize = 12.sp)
        }
        Text(
            formatMoney(e.effectMinor, e.currency, signed = true),
            color = color, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold,
            textDecoration = if (cancelled) TextDecoration.LineThrough else null,
        )
    }
}

// ---------- add debt / payment ----------

@Composable
fun AddEntryScreen(
    snap: Snapshot, isDebt: Boolean, presetParty: String?, presetSide: Side,
    save: (partyId: String, side: Side, currency: String, amount: Long, note: String?, done: (Result<LedgerEntryEntity>) -> Unit) -> Unit,
    undo: (entryId: String, done: (Result<LedgerEntryEntity>) -> Unit) -> Unit,
    snapshotNow: () -> Snapshot, onClose: () -> Unit,
) {
    val t = LocalTokens.current
    var side by remember { mutableStateOf(presetSide) }
    var partyId by remember { mutableStateOf(presetParty) }
    val defaultCur = S.countries.firstOrNull { it.first == snap.business?.country }?.third ?: snap.currencies.firstOrNull() ?: ""
    var currency by remember { mutableStateOf(defaultCur) }
    var proPrompt by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf<LedgerEntryEntity?>(null) }
    var busy by remember { mutableStateOf(false) }
    val customers = side == Side.RECEIVABLE
    val accent = if (!isDebt) t.blue else if (customers) t.teal else t.rust
    val onAccent = Color.White

    val done = saved
    if (done != null) {
        androidx.activity.compose.BackHandler { onClose() }
        val now = snapshotNow()
        val bal = now.balance(done.partyId, Side.valueOf(done.side), done.currency)
        var undoing by remember(done.id) { mutableStateOf(false) }
        Column(Modifier.fillMaxSize().background(t.bg).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            Text("✓", color = t.teal, fontSize = 64.sp, fontWeight = FontWeight.Bold)
            Text(S.saved, color = t.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("saved_title"))
            Spacer(Modifier.height(8.dp))
            Text("${if (done.type == "DEBT") S.debtWord(done.side == "RECEIVABLE") else S.paymentWord(done.side == "RECEIVABLE")}: " + formatMoney(done.amountMinor, done.currency), color = t.text, fontSize = 18.sp)
            Text("${S.newBalance}: " + formatMoney(bal, done.currency), color = t.textSecondary, fontSize = 18.sp, modifier = Modifier.testTag("saved_balance"))
            Spacer(Modifier.weight(1f))
            error?.let { Text(it, color = t.rust, modifier = Modifier.padding(bottom = 8.dp)) }
            // 10 seconds to undo, then the button goes away (the entry can still be cancelled from its details).
            var left by remember(done.id) { mutableStateOf(10) }
            androidx.compose.runtime.LaunchedEffect(done.id) { while (left > 0) { kotlinx.coroutines.delay(1000); left-- } }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (left > 0) SoftButton(S.undo + " (" + left + ")", "undo", Modifier.weight(1f), enabled = !undoing) {
                    undoing = true
                    undo(done.id) { r -> undoing = false; if (r is Result.Ok) onClose() else error = S.errGeneric }
                }
                BigButton(S.done, "done", Modifier.weight(1f), onClick = onClose)
            }
        }
        return
    }

    val amount = parseAmount(text)
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(if (isDebt) S.debtWord(customers) else S.paymentWord(customers), onClose)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (presetParty == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(customers, { side = Side.RECEIVABLE; partyId = null }, label = { Text(S.customers) }, shape = RoundedCornerShape(12.dp), colors = qChipColors(), border = qChipBorder(customers), modifier = Modifier.testTag("side_customers"))
                    FilterChip(!customers, { side = Side.PAYABLE; partyId = null }, label = { Text(S.suppliers) }, shape = RoundedCornerShape(12.dp), colors = qChipColors(), border = qChipBorder(!customers), modifier = Modifier.testTag("side_suppliers"))
                }
                Text(S.chooseParty, color = t.textSecondary, fontSize = 14.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(snap.partiesOf(side), key = { it.id }) { p ->
                        FilterChip(partyId == p.id, { partyId = p.id }, label = { Text(p.name) }, shape = RoundedCornerShape(12.dp), colors = qChipColors(), border = qChipBorder(partyId == p.id), modifier = Modifier.testTag("pick_${p.name}"))
                    }
                }
            } else Text(snap.party(presetParty)?.name ?: "", color = t.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            // Currency is chosen per transaction; default is the country currency (owner, Telegram 33058559).
            // Free plan: country currency and currencies the books already use. Others show a Pro prompt.
            val allowed = (listOf(defaultCur) + snap.activeCurrencies()).toSet()
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items((S.countries.map { it.third } + snap.activeCurrencies()).distinct()) { c ->
                    FilterChip(currency == c, {
                        if (c in allowed || app.qayyid.data.Entitlement.pro) currency = c else proPrompt = true
                    }, label = { Text(S.currencyName(c) + if (c !in allowed && !app.qayyid.data.Entitlement.pro) " 🔒" else "") }, shape = RoundedCornerShape(12.dp), colors = qChipColors(), border = qChipBorder(currency == c), modifier = Modifier.testTag("cur_$c"))
                }
            }
            if (proPrompt) QayyidDialog(
                onDismiss = { proPrompt = false }, title = S.proTitle,
                confirmButton = { TextButton({ proPrompt = false }, modifier = Modifier.testTag("pro_ok")) { Text(S.ok) } },
                dismissButton = {}, content = { Text(S.proText, modifier = Modifier.testTag("pro_text")) },
            )
            Box(Modifier.fillMaxWidth().background(t.surface, RoundedCornerShape(16.dp)).border(1.dp, t.border, RoundedCornerShape(16.dp)).padding(16.dp)) {
                Column {
                    Text(S.amount, color = t.textSecondary, fontSize = 14.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                        FitAmountText(isolate(groupTyped(text)), if (text.isEmpty()) t.textSecondary else accent, 36f, FontWeight.Bold, Modifier.weight(1f, fill = false).testTag("amount_text"))
                        Spacer(Modifier.width(8.dp))
                        Text(S.currencyName(currency), color = t.textSecondary, fontSize = 14.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
            if (!isDebt && partyId != null) {
                val due = snap.balance(partyId!!, side, currency)
                if (due > 0) SoftButton(S.fullAmount + "  " + formatMinor(due), "full_amount") { text = formatMinor(due).filter { it.isDigit() || it == '.' } }
            }
            OutlinedTextField(note, { note = it }, label = { Text(S.note) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("note"))
            error?.let { Text(it, color = t.rust, fontSize = 14.sp, modifier = Modifier.testTag("error")) }
        }
        NumberPad { k ->
                error = null
                text = when {
                    k == "⌫" -> text.dropLast(1)
                    k == "." -> if (text.contains('.')) text else (if (text.isEmpty()) "0." else "$text.")
                    text.contains('.') && text.substringAfter('.').length >= 2 -> text
                    text == "0" -> k
                    !text.contains('.') && text.length >= 11 -> text // 11 integer digits is the ledger cap (10^13 minor units); decimals still allowed
                    else -> text + k
                }
            }
        Box(Modifier.padding(16.dp)) {
            BigButton(S.save + ": " + (if (isDebt) S.debtWord(customers) else S.paymentWord(customers)), "save", color = accent, onColor = onAccent,
                enabled = !busy && partyId != null && currency.isNotEmpty()) {
                val a = amount
                val wholeDigits = text.substringBefore('.').ifEmpty { "0" }
                if (a == null) { error = if (wholeDigits.length > 11) S.errTooBig else S.errAmount; return@BigButton }
                if (a <= 0) { error = S.errAmount; return@BigButton }
                busy = true
                save(partyId!!, side, currency, a, note.ifBlank { null }) { r ->
                    busy = false
                    when (r) {
                        is Result.Ok -> saved = r.value
                        is Result.Err -> error = when (r.error) { LedgerError.AmountTooLarge -> S.errTooBig; LedgerError.AmountNotPositive -> S.errAmount; else -> S.errGeneric }
                    }
                }
            }
        }
    }
}

// ---------- transaction details ----------

@Composable
fun EntryDetailsScreen(snap: Snapshot, entryId: String, onCancelEntry: (String, (Result<LedgerEntryEntity>) -> Unit) -> Unit, onBack: () -> Unit) {
    val t = LocalTokens.current
    val e = snap.entry(entryId)
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.details, onBack)
        if (e == null) return@Column
        val cancelled = e.id in snap.reversedIds
        val word = when (e.type) { "DEBT" -> S.debtWord(e.side == "RECEIVABLE"); "PAYMENT" -> S.paymentWord(e.side == "RECEIVABLE"); else -> S.reversal }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(word + if (cancelled) " (${S.cancelled})" else "", color = t.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(snap.party(e.partyId)?.name ?: "", color = t.textSecondary, fontSize = 16.sp)
                    Text(formatMoney(e.amountMinor, e.currency), color = t.text, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                        textDecoration = if (cancelled) TextDecoration.LineThrough else null)
                    Text("${S.reference}: ${isolate(e.reference)}", color = t.textSecondary)
                    Text("${S.date}: ${isolate(e.entryDate)}", color = t.textSecondary)
                    e.description?.let { Text(it, color = t.text) }
                }
            }
            if (e.type != "REVERSAL" && !cancelled) {
                Text(S.cancelExplain, color = t.textSecondary, fontSize = 14.sp)
                BigButton(S.cancelEntry, "cancel_entry", color = t.rust, onColor = t.onRust, enabled = !busy) { confirm = true }
            }
            msg?.let { Text(it, color = t.rust, modifier = Modifier.testTag("error")) }
        }
    }
    if (confirm) {
        QayyidDialog(
            onDismiss = { confirm = false }, title = S.cancelEntry, content = { Text(S.cancelExplain) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    confirm = false
                    busy = true
                    onCancelEntry(entryId) { r ->
                        busy = false
                        if (r is Result.Err) msg = when (r.error) { LedgerError.DebtHasActiveAllocations -> S.errHasPayments; LedgerError.AlreadyReversed -> S.errAlreadyCancelled; else -> S.errGeneric }
                    }
                }, modifier = Modifier.testTag("confirm_cancel")) { Text(S.cancelEntry, color = t.rust) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(S.back) } },
        )
    }
}

/** Collection tab: customers who owe, oldest unpaid debt first, colour by debt age (0-30 amber-light, 31-60 amber, 61-90 orange, 90+ terracotta). */
@Composable
fun CollectionScreen(snap: Snapshot, onParty: (String) -> Unit) {
    val t = LocalTokens.current
    val rctx = androidx.compose.ui.platform.LocalContext.current
    val qapp = rctx.applicationContext as app.qayyid.QayyidApp
    val todayD = app.qayyid.data.LocalClock.today()
    val items = remember(snap, todayD) { snap.collection(todayD) }
    var remindTick by remember { mutableStateOf(0) }
    var lastTapMs by remember { mutableStateOf(0L) }
    var remindMsg by remember { mutableStateOf<String?>(null) }
    var again by remember { mutableStateOf<Pair<app.qayyid.data.Snapshot.CollectionItem, String>?>(null) }
    val reps = remember(snap, todayD) { items.associate { (it.partyId + "|" + it.currency) to snap.repayment(it.partyId, it.currency, todayD) } }
    val remindAfterDays = qapp.prefs.remindAfterDays
    val remindGroups = remember(snap, remindTick, todayD, remindAfterDays) {
        app.qayyid.domain.RemindToday.groups(items.map { app.qayyid.domain.RemindToday.Row(it.partyId, it.name, it.phone, it.currency, it.openMinor, it.oldestDays) }, remindAfterDays)
    }
    fun openReminder(it0: app.qayyid.data.Snapshot.CollectionItem, number: String) {
        val amount = formatMinor(it0.openMinor).filter { c -> c != '\u2066' && c != '\u2069' }
        val link = app.qayyid.domain.Phone.whatsappLink(number, S.customerReminderText(it0.name, amount, S.currencyShort(it0.currency)))
        try { app.qayyid.data.ShareStatement.openWhatsappLink(rctx, link); qapp.prefs.setLastWhatsappReminder(it0.partyId + "|" + it0.currency, todayD.toString()); remindTick++; remindMsg = null }
        catch (_: android.content.ActivityNotFoundException) { remindMsg = S.noWhatsapp }
    }
    again?.let { (it0, number) ->
        QayyidDialog(onDismiss = { again = null }, title = S.remindAgainTitle,
            confirmButton = { androidx.compose.material3.TextButton(onClick = { again = null; openReminder(it0, number) }, modifier = Modifier.testTag("remind_again_yes")) { Text(S.remindAgainYes) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { again = null }, modifier = Modifier.testTag("remind_again_no")) { Text(S.back) } },
            content = { Text(S.remindAgainText(S.daysAgo(app.qayyid.domain.RemindToday.daysSince(qapp.prefs.lastWhatsappReminder(it0.partyId + "|" + it0.currency), todayD) ?: 0L))) })
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(S.collection, null)
        LazyColumn(Modifier.weight(1f).testTag("collection_list"), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp, 4.dp, 12.dp, 80.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item { Text(S.remindTodayTitle, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("remind_title")) }
            if (remindGroups.isEmpty()) item { Text(S.remindTodayEmpty, color = t.textSecondary, fontSize = 13.sp, modifier = Modifier.testTag("remind_empty")) }
            else {
                item { Text(S.remindTodayNote, color = t.textSecondary, fontSize = 11.sp) }
                remindMsg?.let { m -> item { Text(m, color = t.rust, fontSize = 12.sp, modifier = Modifier.testTag("remind_msg")) } }
                for (g in remindGroups) {
                    item(key = "rg_" + g.currency) { Text(S.currencyName(g.currency), color = t.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                    items(g.rows, key = { "rr_" + it.partyId + "|" + it.currency }) { r ->
                        val ci = items.first { x -> x.partyId == r.partyId && x.currency == r.currency }
                        val number = r.phone?.let { app.qayyid.domain.Phone.international(it, snap.business?.country) }
                        val key = r.partyId + "|" + r.currency
                        val last = qapp.prefs.lastWhatsappReminder(key)
                        val recent = app.qayyid.domain.RemindToday.remindedRecently(last, todayD)
                        val lastDays = app.qayyid.domain.RemindToday.daysSince(last, todayD)
                        Column(Modifier.fillMaxWidth().background(t.surface, RoundedCornerShape(18.dp)).clickable { onParty(r.partyId) }
                            .padding(horizontal = 12.dp, vertical = 10.dp).testTag("remind_row_" + r.name + "_" + r.currency).let { if (recent) it.alpha(0.6f) else it },
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.name, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text(S.daysAgo(r.oldestDays), color = t.textSecondary, fontSize = 11.sp)
                                    reps[r.partyId + "|" + r.currency]?.state?.takeIf { it != app.qayyid.domain.RepaymentBadge.State.NO_HISTORY }?.let { RepaymentChip(it, "badge_remind_" + r.name + "_" + r.currency, Modifier.padding(top = 3.dp)) }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    FitAmountText(formatMinor(r.openMinor), t.teal, 14f, FontWeight.Bold)
                                    Text(S.currencyName(r.currency), color = t.textSecondary, fontSize = 10.sp, maxLines = 1, softWrap = false)
                                }
                            }
                            if (lastDays != null) Text(S.remindOpened + " - " + S.remindLast(S.daysAgo(lastDays)), color = t.textSecondary, fontSize = 11.sp, modifier = Modifier.testTag("remind_last_" + r.name + "_" + r.currency))
                            if (number == null) {
                                Text(S.remindNoPhone, color = t.rust, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("remind_nophone_" + r.name + "_" + r.currency))
                            } else SoftButton(S.remindTodayButton, "remind_btn_" + r.name + "_" + r.currency, Modifier.fillMaxWidth().semantics { contentDescription = S.remindTodayButtonDesc(r.name) }) {
                                val now = System.currentTimeMillis()
                                if (now - lastTapMs < 2000L) return@SoftButton
                                lastTapMs = now
                                if (recent) again = ci to number else openReminder(ci, number)
                            }
                        }
                    }
                }
            }
            if (items.isEmpty()) item { Text(S.collectionEmpty, color = t.textSecondary, fontSize = 13.sp, modifier = Modifier.testTag("collection_empty")) }
            else item { Text(S.collectionNote, color = t.textSecondary, fontSize = 11.sp, modifier = Modifier.padding(bottom = 4.dp)) }
            items(items, key = { it.partyId + it.currency }) { it0 ->
                val bucket = if (it0.oldestDays <= 30) 0 else if (it0.oldestDays <= 60) 1 else if (it0.oldestDays <= 90) 2 else 3
                // Both themes: every pill text passes 4.5:1 on its tint (the old light tints with light-theme text were unreadable in dark mode).
                val tint = if (t.isDark) listOf(t.amberTint, Color(0xFF4A3510), Color(0xFF4A2A14), t.rustTint)[bucket] else listOf(t.amberTint, Color(0xFFFBE7BE), Color(0xFFF8D9B8), t.rustTint)[bucket]
                val fg = if (t.isDark) listOf(t.amber, t.amber, Color(0xFFF2B27A), t.rust)[bucket] else listOf(t.amber, t.amber, Color(0xFF8A4E14), t.rust)[bucket]
                Row(Modifier.fillMaxWidth().background(t.surface, RoundedCornerShape(18.dp)).clickable { onParty(it0.partyId) }.padding(horizontal = 12.dp, vertical = 10.dp).testTag("collect_${it0.name}"),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(it0.name.take(1), t.tealTint, t.teal, 36)
                    Column(Modifier.weight(1f)) {
                        Text(it0.name, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(S.daysAgo(it0.oldestDays), color = fg, fontSize = 11.sp, modifier = Modifier.background(tint, RoundedCornerShape(99.dp)).padding(horizontal = 8.dp, vertical = 1.dp).testTag("collect_age_${it0.name}"))
                        reps[it0.partyId + "|" + it0.currency]?.state?.takeIf { it != app.qayyid.domain.RepaymentBadge.State.NO_HISTORY }?.let { RepaymentChip(it, "badge_" + it0.name + "_" + it0.currency, Modifier.padding(top = 3.dp)) }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        FitAmountText(formatMinor(it0.openMinor), t.teal, 14f, FontWeight.Bold)
                        Text(S.currencyName(it0.currency), color = t.textSecondary, fontSize = 10.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun PeriodDateField(
    label: String,
    value: String,
    isError: Boolean,
    supportingText: @Composable (() -> Unit)?,
    tag: String,
    modifier: Modifier = Modifier,
    onOpenPicker: () -> Unit,
    onClear: () -> Unit,
) {
    val t = LocalTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Release) onOpenPicker()
        }
    }
    OutlinedTextField(
        value = value,
        onValueChange = {},
        readOnly = true,
        singleLine = true,
        label = { Text(label) },
        placeholder = { Text(S.chooseDate, fontSize = 12.sp) },
        isError = isError,
        supportingText = supportingText,
        interactionSource = interactionSource,
        trailingIcon = {
            if (value.isNotEmpty()) {
                Box(
                    Modifier.size(36.dp).clickable(onClick = onClear),
                    contentAlignment = Alignment.Center,
                ) { Text("✕", color = t.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            } else {
                Box(
                    Modifier.size(36.dp).clickable(onClick = onOpenPicker),
                    contentAlignment = Alignment.Center,
                ) { CalendarGlyph(t.textSecondary) }
            }
        },
        modifier = modifier.testTag(tag),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeriodDatePickerDialog(
    initialIso: String,
    onSelect: (String) -> Unit,
    onClear: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val initDate = remember(initialIso) {
        if (app.qayyid.domain.IsoDate.isValid(initialIso)) java.time.LocalDate.parse(initialIso)
        else app.qayyid.data.LocalClock.today()
    }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initDate.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val ms = state.selectedDateMillis
                if (ms != null) {
                    val iso = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
                    onSelect(iso)
                } else onDismiss()
            }) { Text(S.done) }
        },
        dismissButton = {
            Row {
                if (onClear != null) TextButton(onClick = onClear) { Text(S.clearDate) }
                TextButton(onClick = onDismiss) { Text(S.baseChangeCancel) }
            }
        },
    ) {
        DatePicker(state = state)
    }
}
