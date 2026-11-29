package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
    onAddNamed: (name: String, side: Side, debt: Boolean) -> Unit,
    onAddByPhone: (side: Side) -> Unit,
    onBack: () -> Unit,
) {
    val t = LocalTokens.current
    var side by remember { mutableStateOf<Side?>(null) }
    var debt by remember { mutableStateOf<Boolean?>(null) }
    var query by remember { mutableStateOf("") }
    fun back() { when { debt != null -> debt = null; side != null -> side = null; else -> onBack() } }
    androidx.activity.compose.BackHandler(enabled = side != null) { back() }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.newTx.removePrefix("＋ "), ::back)
        val sd = side
        val d = debt
        when {
            sd == null -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(S.whoWith, color = t.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Choice(S.kindCustomer, S.kindCustomerHint, "kind_customer", t.teal) { side = Side.RECEIVABLE }
                Choice(S.kindSupplier, S.kindSupplierHint, "kind_supplier", t.rust) { side = Side.PAYABLE }
            }
            d == null -> {
                val cust = sd == Side.RECEIVABLE
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(S.whatHappened, color = t.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Choice(S.debtWord(cust), if (cust) S.actDebtHint else S.actSupDebtHint, "act_debt", t.navy) { debt = true }
                    Choice(S.paymentWord(cust), if (cust) S.actPaymentHint else S.actSupPaymentHint, "act_payment", if (cust) t.teal else t.rust) { debt = false }
                }
            }
            else -> {
                val cust = sd == Side.RECEIVABLE
                val all = snap.partiesOf(sd)
                val shown = all.filter { PersonSearch.matches(it.name, it.phone, query) }.take(6)
                val q = query.trim()
                val numeric = q.isNotEmpty() && PersonSearch.digits(q).length == PersonSearch.normalize(q).replace(" ", "").replace("+", "").replace("-", "").length
                Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text((if (d) S.debtWord(cust) else S.paymentWord(cust)), color = t.textSecondary, fontSize = 14.sp)
                    OutlinedTextField(query, { query = it }, placeholder = { Text(S.pickPerson) }, singleLine = true,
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
                                Modifier.fillMaxWidth().border(2.dp, t.navy, RoundedCornerShape(14.dp)).clickable {
                                    if (numeric) onAddByPhone(sd) else onAddNamed(q, sd, d)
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
private fun Choice(title: String, hint: String, tag: String, accent: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(
        Modifier.fillMaxWidth().background(t.surface, RoundedCornerShape(16.dp)).border(1.dp, t.border, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(18.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            Text(hint, color = t.textSecondary, fontSize = 14.sp)
        }
        Text("‹", color = t.textSecondary, fontSize = 24.sp)
    }
}
