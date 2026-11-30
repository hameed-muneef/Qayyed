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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.S
import app.qayyid.data.Snapshot
import app.qayyid.domain.PersonSearch
import app.qayyid.domain.Side

/**
 * New transaction (owner, Telegram 33042889, 33044961, 33047908):
 * 1) customer or supplier, 2) the two actions that fit, 3) pick the person with live search or add one, then the amount screen.
 */
@Composable
fun NewTxScreen(
    snap: Snapshot,
    onPicked: (debt: Boolean, partyId: String, side: Side) -> Unit,
    onAddNamed: (name: String, side: Side, debt: Boolean, onFail: () -> Unit) -> Unit,
    onAddByPhone: (side: Side, phone: String) -> Unit,
    onBack: () -> Unit,
    cashbookEnabled: Boolean = false,
    onCashKind: ((app.qayyid.data.CashKind) -> Unit)? = null,
) {
    val t = LocalTokens.current
    var side by remember { mutableStateOf<Side?>(null) }
    var debt by remember { mutableStateOf<Boolean?>(null) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun back() { when { debt != null -> { debt = null; busy = false }; side != null -> { side = null; busy = false }; else -> onBack() } }
    androidx.activity.compose.BackHandler(enabled = side != null) { back() }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.newTx.removePrefix("＋ "), ::back)
        val sd = side
        val d = debt
        when {
            sd == null -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (cashbookEnabled && onCashKind != null) {
                    Text(S.newTxDebtsSection, color = t.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CompactChoice(S.kindCustomer, "☺", "kind_customer", t.teal, t.tealTint, Modifier.weight(1f)) { side = Side.RECEIVABLE }
                        CompactChoice(S.kindSupplier, "▣", "kind_supplier", t.lav, t.lavTint, Modifier.weight(1f)) { side = Side.PAYABLE }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(S.newTxCashSection, color = t.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CompactChoice(S.cashIncomeWord, "↓", "kind_cash_income", t.teal, t.tealTint, Modifier.weight(1f)) { onCashKind(app.qayyid.data.CashKind.INCOME) }
                        CompactChoice(S.cashExpenseWord, "↑", "kind_cash_expense", t.rust, t.rustTint, Modifier.weight(1f)) { onCashKind(app.qayyid.data.CashKind.EXPENSE) }
                    }
                } else {
                    Choice(S.kindCustomer, "☺", "kind_customer", t.teal, t.tealTint) { side = Side.RECEIVABLE }
                    Choice(S.kindSupplier, "▣", "kind_supplier", t.lav, t.lavTint) { side = Side.PAYABLE }
                }
            }
            d == null -> {
                val cust = sd == Side.RECEIVABLE
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Choice(S.debtWord(cust), "＋", "act_debt", if (cust) t.teal else t.rust, if (cust) t.tealTint else t.rustTint) { debt = true }
                    Choice(S.paymentWord(cust), "↓", "act_payment", t.blue, t.blueTint) { debt = false }
                }
            }
            else -> {
                val cust = sd == Side.RECEIVABLE
                val all = snap.partiesOf(sd)
                val shown = all.filter { PersonSearch.matches(it.name, it.phone, query) }.take(6)
                val q = query.trim()
                val digits = PersonSearch.digits(q)
                val numeric = digits.isNotEmpty() && digits.length == PersonSearch.normalize(q).replace(" ", "").replace("+", "").replace("-", "").length
                val pillFg = if (!d) t.blue else if (cust) t.teal else t.rust
                val pillBg = if (!d) t.blueTint else if (cust) t.tealTint else t.rustTint
                Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text((if (cust) S.kindCustomer else S.kindSupplier) + " · " + (if (d) S.debtWord(cust) else S.paymentWord(cust)), color = pillFg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.background(pillBg, RoundedCornerShape(99.dp)).padding(horizontal = 10.dp, vertical = 3.dp))
                    OutlinedTextField(query, { query = it }, placeholder = { Text(S.pickPerson) }, singleLine = true,
                        leadingIcon = { SearchGlyph(t.textSecondary) }, shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().testTag("person_search"))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (shown.isNotEmpty()) item { Text(S.suggestions, color = t.textSecondary, fontSize = 13.sp) }
                        items(shown, key = { it.id }) { p ->
                            Row(
                                Modifier.fillMaxWidth().background(t.surface, RoundedCornerShape(14.dp)).border(1.dp, t.border, RoundedCornerShape(14.dp))
                                    .clickable { onPicked(d, p.id, sd) }.padding(14.dp).testTag("person_${p.name}"),
                                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.name, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                    p.phone?.let { Text(isolate(it), color = t.textSecondary, fontSize = 14.sp) }
                                }
                                snap.balances(p.id, sd).filter { it.second != 0L }.firstOrNull()?.let { (c, v) ->
                                    Text(formatMoney(v, c), color = if (cust) t.teal else t.rust, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                }
                            }
                        }
                        // inline add: always offered once something is typed and no person has exactly that name
                        if (q.isNotEmpty() && all.none { PersonSearch.normalize(it.name) == PersonSearch.normalize(q) }) item {
                            Row(
                                Modifier.fillMaxWidth().border(2.dp, t.navy, RoundedCornerShape(14.dp)).clickable(enabled = !busy) {
                                    if (numeric) onAddByPhone(sd, q)
                                    else {
                                        busy = true
                                        onAddNamed(q, sd, d) { busy = false }
                                    }
                                }.padding(14.dp).testTag("add_new_person"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (numeric) S.addNewByPhone + " " + isolate(q)
                                    else (if (cust) S.addNewCustomerNamed else S.addNewSupplierNamed) + " \"" + q + "\"",
                                    color = t.navy, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        if (all.isEmpty() && q.isEmpty()) item { Text(if (cust) S.emptyCustomers else S.emptySuppliers, color = t.textSecondary) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Choice(title: String, glyph: String, tag: String, accent: androidx.compose.ui.graphics.Color, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    val t = LocalTokens.current
    val shape = RoundedCornerShape(26.dp)
    Column(
        Modifier.fillMaxWidth().height(150.dp).background(tint, shape).border(1.dp, accent.copy(alpha = 0.18f), shape).clickable(onClick = onClick).testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        IconBadge(glyph, t.surface.copy(alpha = 0.92f), accent, 56)
        Spacer(Modifier.height(10.dp))
        Text(title, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CompactChoice(title: String, glyph: String, tag: String, accent: androidx.compose.ui.graphics.Color, tint: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val t = LocalTokens.current
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier.height(126.dp).background(tint, shape).border(1.dp, accent.copy(alpha = 0.2f), shape).clickable(onClick = onClick).testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        IconBadge(glyph, t.surface.copy(alpha = 0.92f), accent, 46)
        Spacer(Modifier.height(8.dp))
        Text(title, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}
