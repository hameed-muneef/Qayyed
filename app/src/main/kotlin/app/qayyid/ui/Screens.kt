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
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    Column(Modifier.fillMaxSize().background(t.navy).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        Text("📒", fontSize = 64.sp)
        Text(S.appName, color = t.onNavy, fontSize = 40.sp, fontWeight = FontWeight.Bold)
        Text(S.tagline, color = t.onNavy.copy(alpha = 0.8f), fontSize = 16.sp)
        Spacer(Modifier.height(32.dp))
        listOf(S.welcome1, S.welcome2, S.welcome3).forEach {
            Text("✓  $it", color = t.onNavy, fontSize = 18.sp, modifier = Modifier.padding(vertical = 6.dp))
        }
        Spacer(Modifier.weight(1f))
        BigButton(S.start, "start", color = t.onNavy, onColor = t.navy, onClick = onStart)
        TextButton(onClick = onRestore, modifier = Modifier.testTag("welcome_restore")) { Text(S.restoreFromBackup, color = t.onNavy, fontSize = 16.sp) }
    }
}

@Composable
fun ProfileScreen(onDone: (name: String, country: String, currency: String) -> Unit, onBack: () -> Unit) {
    val t = LocalTokens.current
    var name by remember { mutableStateOf("") }
    var country by remember { mutableStateOf("YE") }
    var showError by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.shopName, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(
                value = name, onValueChange = { name = it; showError = false }, label = { Text(S.shopName) },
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
            BigButton(S.next, "continue") {
                if (name.isBlank()) showError = true
                else onDone(name.trim(), country, S.countries.first { it.first == country }.third)
            }
        }
    }
}

// ---------- tabs ----------

@Composable
fun MainScaffold(
    tab: Int, onTab: (Int) -> Unit, snap: Snapshot, onNewDebt: () -> Unit, onNewPayment: () -> Unit,
    onAddParty: (Side) -> Unit, onParty: (String, Side) -> Unit, onEntry: (String) -> Unit, onMore: (String) -> Unit,
) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxSize().background(t.bg)) {
        Box(Modifier.weight(1f)) {
            when (tab) {
                0 -> HomeScreen(snap, onNewDebt, onNewPayment, { onAddParty(Side.RECEIVABLE) }, onEntry)
                1 -> PartyListScreen(snap, Side.RECEIVABLE, onAddParty, onParty)
                2 -> PartyListScreen(snap, Side.PAYABLE, onAddParty, onParty)
                3 -> SoonScreen(S.collection)
                else -> MoreScreen(onMore)
            }
        }
        NavigationBar(containerColor = t.surface) {
            listOf(S.home to "🏠", S.customers to "👥", S.suppliers to "🚚", S.collection to "🔔", S.more to "⋯").forEachIndexed { i, (label, glyph) ->
                NavigationBarItem(
                    selected = tab == i, onClick = { onTab(i) },
                    icon = { Text(glyph, fontSize = 20.sp) }, label = { Text(label, fontSize = 12.sp) },
                    modifier = Modifier.testTag("tab_$i"),
                )
            }
        }
    }
}

@Composable
fun MoreScreen(onOpen: (String) -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxSize()) {
        TopBar(S.more, null)
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("backup" to S.backupTitle, "security" to S.security, "settings" to S.settings).forEach { (id, label) ->
                Row(
                    Modifier.fillMaxWidth().background(t.surface, RoundedCornerShape(14.dp)).border(1.dp, t.border, RoundedCornerShape(14.dp))
                        .clickable { onOpen(id) }.padding(16.dp).testTag("menu_$id"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) { Text(label, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold); Text("‹", color = t.textSecondary, fontSize = 20.sp) }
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
fun HomeScreen(snap: Snapshot, onNewDebt: () -> Unit, onNewPayment: () -> Unit, onAddFirst: () -> Unit, onEntry: (String) -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxSize()) {
        TopBar(snap.business?.name ?: S.appName, null)
        if (snap.parties.isEmpty()) {
            EmptyState(S.emptyHome, S.addFirstCustomer, "add_first", onAddFirst)
            return@Column
        }
        LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { SummaryCard(S.owedToYou, snap.totals(Side.RECEIVABLE), t.teal, t.tealTint, Modifier.testTag("card_receivable")) }
            item { SummaryCard(S.youOwe, snap.totals(Side.PAYABLE), t.rust, t.rustTint, Modifier.testTag("card_payable")) }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BigButton(S.debtWord(true), "new_debt", Modifier.weight(1f), onClick = onNewDebt)
                    BigButton(S.paymentWord(true), "new_payment", Modifier.weight(1f), color = t.teal, onColor = t.onTeal, onClick = onNewPayment)
                }
            }
            item { Text(S.recent, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = t.text) }
            items(snap.recent(10), key = { it.id }) { e -> EntryRow(snap, e, showParty = true) { onEntry(e.id) } }
        }
    }
}

@Composable
fun EntryRow(snap: Snapshot, e: LedgerEntryEntity, showParty: Boolean, onClick: () -> Unit) {
    val t = LocalTokens.current
    val cancelled = e.id in snap.reversedIds
    val word = when (e.type) { "DEBT" -> S.debtWord(e.side == "RECEIVABLE"); "PAYMENT" -> S.paymentWord(e.side == "RECEIVABLE"); else -> S.reversal }
    val color = when {
        cancelled -> t.textSecondary
        e.type == "REVERSAL" -> t.amber
        e.type == "PAYMENT" -> if (e.side == "RECEIVABLE") t.teal else t.rust
        else -> t.navy
    }
    Row(
        Modifier.fillMaxWidth().background(t.surface, RoundedCornerShape(14.dp)).border(1.dp, t.border, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(12.dp).testTag("entry_${e.reference}"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f)) {
            val who = if (showParty) snap.party(e.partyId)?.name ?: "" else ""
            Text(if (who.isNotEmpty()) "$word · $who" else word, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(buildString { append(isolate(e.entryDate)); if (cancelled) append("  ·  ${S.cancelled}") }, color = t.textSecondary, fontSize = 12.sp)
        }
        Text(
            formatMoney(e.effectMinor, e.currency, signed = true),
            color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold,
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
    val shown = all.filter { query.isBlank() || it.name.contains(query.trim(), true) || (it.phone ?: "").contains(query.trim()) }
    Column(Modifier.fillMaxSize()) {
        TopBar(if (customers) S.customers else S.suppliers, null)
        if (all.isEmpty()) {
            EmptyState(if (customers) S.emptyCustomers else S.emptySuppliers, if (customers) S.newCustomer else S.newSupplier, "add_party") { onAdd(side) }
            return@Column
        }
        OutlinedTextField(query, { query = it }, placeholder = { Text(S.search) }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 4.dp).testTag("search"))
        LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { it.id }) { p ->
                Row(
                    Modifier.fillMaxWidth().background(t.surface, RoundedCornerShape(14.dp)).border(1.dp, t.border, RoundedCornerShape(14.dp))
                        .clickable { onParty(p.id, side) }.padding(14.dp).testTag("party_${p.name}"),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        p.phone?.let { Text(isolate(it), color = t.textSecondary, fontSize = 14.sp) }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        val bal = snap.balances(p.id, side).filter { it.second != 0L }
                        if (bal.isEmpty()) Text(S.settled, color = t.textSecondary, fontSize = 14.sp)
                        bal.forEach { (c, v) -> Text(formatMoney(v, c), color = if (customers) t.teal else t.rust, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                    }
                }
            }
        }
        Box(Modifier.padding(16.dp)) { BigButton(if (customers) S.newCustomer else S.newSupplier, "add_party") { onAdd(side) } }
    }
}

// ---------- party ----------

@Composable
fun AddPartyScreen(side: Side, onSave: (String, String?, Boolean, Boolean) -> Unit, onBack: () -> Unit) {
    val t = LocalTokens.current
    val customers = side == Side.RECEIVABLE
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var both by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(if (customers) S.newCustomer.removePrefix("+ ") else S.newSupplier.removePrefix("+ "), onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(name, { name = it; err = false }, label = { Text(S.name) }, isError = err,
                supportingText = { if (err) Text(S.required) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("party_name"))
            OutlinedTextField(phone, { phone = it }, label = { Text(S.phone) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("party_phone"))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (customers) S.alsoSupplier else S.alsoCustomer, color = t.text, fontSize = 16.sp)
                Switch(both, { both = it }, colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = t.teal, checkedThumbColor = t.onTeal, uncheckedTrackColor = t.border, uncheckedThumbColor = t.textSecondary, uncheckedBorderColor = t.textSecondary))
            }
        }
        Box(Modifier.padding(16.dp)) {
            BigButton(S.save, "save") {
                if (name.isBlank()) err = true else onSave(name, phone.ifBlank { null }, customers || both, !customers || both)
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
            p.phone?.let { ph -> item { Text(isolate(ph), color = t.textSecondary, fontSize = 16.sp) } }
            item {
                SummaryCard(S.remainingWord(customers), snap.balances(p.id, side), if (customers) t.teal else t.rust,
                    if (customers) t.tealTint else t.rustTint, Modifier.testTag("profile_balance"))
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BigButton(S.debtWord(customers), "profile_debt", Modifier.weight(1f), onClick = onDebt)
                    BigButton(S.paymentWord(customers), "profile_payment", Modifier.weight(1f), color = if (customers) t.teal else t.rust,
                        onColor = if (customers) t.onTeal else t.onRust, onClick = onPayment)
                }
            }
            items(snap.entriesOf(p.id, side), key = { it.id }) { e -> EntryRow(snap, e, showParty = false) { onEntry(e.id) } }
        }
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
    var currency by remember { mutableStateOf(snap.currencies.firstOrNull() ?: "") }
    var text by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf<LedgerEntryEntity?>(null) }
    var busy by remember { mutableStateOf(false) }
    val customers = side == Side.RECEIVABLE
    val accent = if (isDebt) t.navy else if (customers) t.teal else t.rust
    val onAccent = if (isDebt) t.onNavy else if (customers) t.onTeal else t.onRust

    val done = saved
    if (done != null) {
        val now = snapshotNow()
        val bal = now.balance(done.partyId, Side.valueOf(done.side), done.currency)
        Column(Modifier.fillMaxSize().background(t.bg).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            Text("✓", color = t.teal, fontSize = 64.sp, fontWeight = FontWeight.Bold)
            Text(S.saved, color = t.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("saved_title"))
            Spacer(Modifier.height(8.dp))
            Text("${if (done.type == "DEBT") S.debtWord(done.side == "RECEIVABLE") else S.paymentWord(done.side == "RECEIVABLE")}: " + formatMoney(done.amountMinor, done.currency), color = t.text, fontSize = 18.sp)
            Text("${S.newBalance}: " + formatMoney(bal, done.currency), color = t.textSecondary, fontSize = 18.sp, modifier = Modifier.testTag("saved_balance"))
            Spacer(Modifier.weight(1f))
            error?.let { Text(it, color = t.rust, modifier = Modifier.padding(bottom = 8.dp)) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SoftButton(S.undo, "undo", Modifier.weight(1f)) {
                    undo(done.id) { r -> if (r is Result.Ok) onClose() else error = S.errGeneric }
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
                    FilterChip(customers, { side = Side.RECEIVABLE; partyId = null }, label = { Text(S.customers) }, modifier = Modifier.testTag("side_customers"))
                    FilterChip(!customers, { side = Side.PAYABLE; partyId = null }, label = { Text(S.suppliers) }, modifier = Modifier.testTag("side_suppliers"))
                }
                Text(S.chooseParty, color = t.textSecondary, fontSize = 14.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(snap.partiesOf(side), key = { it.id }) { p ->
                        FilterChip(partyId == p.id, { partyId = p.id }, label = { Text(p.name) }, modifier = Modifier.testTag("pick_${p.name}"))
                    }
                }
            } else Text(snap.party(presetParty)?.name ?: "", color = t.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            if (snap.currencies.size > 1) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(snap.currencies) { c -> FilterChip(currency == c, { currency = c }, label = { Text(S.currencyName(c)) }) }
                }
            }
            Box(Modifier.fillMaxWidth().background(t.surface, RoundedCornerShape(16.dp)).border(1.dp, t.border, RoundedCornerShape(16.dp)).padding(16.dp)) {
                Column {
                    Text(S.amount, color = t.textSecondary, fontSize = 14.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                        Text(isolate(groupTyped(text)), color = if (text.isEmpty()) t.textSecondary else accent, fontSize = 36.sp,
                            fontWeight = FontWeight.Bold, modifier = Modifier.testTag("amount_text"))
                        Text(S.currencyName(currency), color = t.textSecondary, fontSize = 14.sp)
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
                    text.length >= 12 -> text
                    else -> text + k
                }
            }
        Box(Modifier.padding(16.dp)) {
            BigButton(S.save + ": " + (if (isDebt) S.debtWord(customers) else S.paymentWord(customers)), "save", color = accent, onColor = onAccent,
                enabled = !busy && partyId != null && currency.isNotEmpty()) {
                val a = amount
                if (a == null || a <= 0) { error = S.errAmount; return@BigButton }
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
                BigButton(S.cancelEntry, "cancel_entry", color = t.rust, onColor = t.onRust) { confirm = true }
            }
            msg?.let { Text(it, color = t.rust, modifier = Modifier.testTag("error")) }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(S.cancelEntry) }, text = { Text(S.cancelExplain) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onCancelEntry(entryId) { r ->
                        if (r is Result.Err) msg = when (r.error) { LedgerError.DebtHasActiveAllocations -> S.errHasPayments; LedgerError.AlreadyReversed -> S.errAlreadyCancelled; else -> S.errGeneric }
                    }
                }, modifier = Modifier.testTag("confirm_cancel")) { Text(S.cancelEntry, color = t.rust) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(S.back) } },
        )
    }
}
