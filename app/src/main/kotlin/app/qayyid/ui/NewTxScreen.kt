package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.S
import app.qayyid.data.Snapshot
import app.qayyid.domain.PersonSearch
import app.qayyid.domain.Side


// DIAG ONLY: counts layout passes per node on this screen. A layout that never settles names itself: whichever key keeps
// counting once the flow stops moving is the composable requesting measure/layout. Never merged.
private object LayoutDiag {
    private val counts = java.util.concurrent.ConcurrentHashMap<String, Int>()
    fun hit(k: String) { counts.merge(k, 1) { a, b -> a + b } }
    fun drain(): String = counts.entries.sortedBy { it.key }.joinToString(" ") { it.key + "=" + it.value }.also { counts.clear() }
}
// Counts MEASURE passes, not placement changes: a node re-measured to the same bounds never fires onGloballyPositioned.
private fun Modifier.diag(k: String): Modifier = this.layout { measurable, constraints ->
    LayoutDiag.hit(k)
    val p = measurable.measure(constraints)
    layout(p.width, p.height) { p.place(0, 0) }
}
// Does the view that hosts this screen still report a pending measure/layout, and is it still being drawn?
private fun pendOf(v: android.view.View): String = try {
    val m = v.javaClass.methods.firstOrNull { it.name.contains("PendingMeasureOrLayout") }
    if (m != null) { m.isAccessible = true; m.invoke(v).toString() } else {
        val f = v.javaClass.declaredFields.firstOrNull { it.name.contains("measureAndLayoutDelegate") }
        if (f == null) "no-field" else {
            f.isAccessible = true
            val dg = f.get(v)
            val dm = dg!!.javaClass.methods.firstOrNull { it.name.contains("PendingMeasureOrLayout") }
            if (dm == null) "no-delegate-method" else { dm.isAccessible = true; dm.invoke(dg).toString() }
        }
    }
} catch (t: Throwable) { "err:" + t.javaClass.simpleName + ":" + (t.message ?: "").take(40) }

/**
 * New transaction, one screen: search and pick the person, then the amount screen.
 *
 * The side is not asked any more: it follows from the person that was picked, so the app answers a question it can answer
 * itself. The kind (debt or payment) is asked on the amount screen, where the side is already known and the words can be the
 * right ones for a customer or a supplier ("دين عنده" / "دين له عندي"), instead of a neutral word that fits neither.
 * A person who is both a customer and a supplier appears once per side, labelled, rather than being guessed at.
 * A new person is added from the same screen, with the side chosen right there. Cash entries keep their place at the bottom.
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
    var query by remember { mutableStateOf("") }
    var newSide by remember { mutableStateOf(Side.RECEIVABLE) }
    var busy by remember { mutableStateOf(false) }
    val q = query.trim()
    // archived people are not offered, and a person with neither role is not a party for this screen
    val all = snap.parties.filter { it.archivedAt == null && (it.isCustomer || it.isSupplier) }
    val shown = all.filter { PersonSearch.matches(it.name, it.phone, q) }.take(8)
    val digits = PersonSearch.digits(q)
    val numeric = digits.isNotEmpty() && digits.length == PersonSearch.normalize(q).replace(" ", "").replace("+", "").replace("-", "").length
    // Checked per side, not across both: a shop can have a customer X and a supplier X, and the old per-side flow let both
    // be added. A name that exists only in the other role still offers the add for this side; the same name on this side
    // does not, so the same person is never recorded twice on one side.
    val exactOnSide = all.any {
        PersonSearch.normalize(it.name) == PersonSearch.normalize(q) &&
            (if (newSide == Side.RECEIVABLE) it.isCustomer else it.isSupplier)
    }
    // when the results mix customers and suppliers, every row says which one it is, so the side is never a guess
    val mixed = shown.any { it.isCustomer } && shown.any { it.isSupplier }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.newTx.removePrefix("＋ "), onBack)
        Column(Modifier.weight(1f).padding(16.dp).diag("root_col"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.runtime.LaunchedEffect(Unit) {
                val v = androidx.compose.ui.platform.LocalView.current
                var draws = 0
                v.viewTreeObserver.addOnDrawListener(object : android.view.ViewTreeObserver.OnDrawListener { override fun onDraw() { draws++ } })
                var i = 0
                while (true) {
                    kotlinx.coroutines.delay(100)
                    i++
                    val d = LayoutDiag.drain()
                    if (d.isNotEmpty()) android.util.Log.w("QAYYID_LAYOUT", "100ms " + d)
                    if (i % 10 == 0) android.util.Log.w("QAYYID_LAYOUT", "1s pend=" + pendOf(v) + " draws=" + draws + " attached=" + v.isAttachedToWindow + " shown=" + v.isShown + " size=" + v.width + "x" + v.height)
                }
            }
            OutlinedTextField(query, { query = it }, placeholder = { Text(S.pickPerson) }, singleLine = true,
                leadingIcon = { SearchGlyph(t.textSecondary) }, shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().diag("search").testTag("person_search"))
            // The side for a new person, and the add itself, sit in a fixed block right under the field, never inside the
            // scrolling results: a control needed to go on must not depend on how many rows happen to be listed, and the
            // chips cannot live inside the add row or they vanish exactly when they are needed to switch sides.
            if (q.isNotEmpty()) {
                Row(Modifier.diag("chips"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(newSide == Side.RECEIVABLE, { newSide = Side.RECEIVABLE }, label = { Text(S.kindCustomer) },
                        shape = RoundedCornerShape(12.dp), colors = qChipColors(), border = qChipBorder(newSide == Side.RECEIVABLE),
                        modifier = Modifier.testTag("new_side_customer"))
                    FilterChip(newSide == Side.PAYABLE, { newSide = Side.PAYABLE }, label = { Text(S.kindSupplier) },
                        shape = RoundedCornerShape(12.dp), colors = qChipColors(), border = qChipBorder(newSide == Side.PAYABLE),
                        modifier = Modifier.testTag("new_side_supplier"))
                }
            }
            // inline add: offered once something is typed and this side does not already have that name
            if (q.isNotEmpty() && !exactOnSide) {
                Row(
                    Modifier.fillMaxWidth().diag("add_row").border(2.dp, t.navy, RoundedCornerShape(14.dp)).clickable(enabled = !busy) {
                        if (numeric) onAddByPhone(newSide, q)
                        else {
                            busy = true
                            onAddNamed(q, newSide, true) { busy = false }
                        }
                    }.padding(14.dp).testTag("add_new_person"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (numeric) S.addNewByPhone + " " + isolate(q)
                        else (if (newSide == Side.RECEIVABLE) S.addNewCustomerNamed else S.addNewSupplierNamed) + " \"" + q + "\"",
                        color = t.navy, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    )
                }
            }
            LazyColumn(Modifier.weight(1f).diag("list"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (shown.isNotEmpty()) item { Text(S.suggestions, color = t.textSecondary, fontSize = 13.sp) }
                items(shown, key = { it.id }) { p ->
                    // A person can be a customer, a supplier, or both; both means one row per side, never a guess.
                    val sides = listOfNotNull(
                        if (p.isCustomer) Side.RECEIVABLE else null,
                        if (p.isSupplier) Side.PAYABLE else null,
                    ).ifEmpty { listOf(Side.RECEIVABLE) }
                    // two separate records can share a name (a customer X and a supplier X); the row tag carries the side
                    // whenever the name alone would not be unique, so no two rows ever answer to the same tag
                    val sameName = all.any { it.id != p.id && PersonSearch.normalize(it.name) == PersonSearch.normalize(p.name) }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        sides.forEach { sd ->
                            val cust = sd == Side.RECEIVABLE
                            val tag = if (sides.size == 1 && !sameName) "person_" + p.name
                            else "person_" + p.name + "_" + (if (cust) "customer" else "supplier")
                            Row(
                                Modifier.fillMaxWidth().background(t.surface, RoundedCornerShape(14.dp)).border(1.dp, t.border, RoundedCornerShape(14.dp))
                                    .clickable { onPicked(true, p.id, sd) }.padding(14.dp).testTag(tag),
                                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.name, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                    p.phone?.let { Text(isolate(it), color = t.textSecondary, fontSize = 14.sp) }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (sides.size > 1 || mixed) Text(if (cust) S.kindCustomer else S.kindSupplier, color = t.textSecondary, fontSize = 12.sp)
                                    snap.balances(p.id, sd).filter { it.second != 0L }.firstOrNull()?.let { (c, v) ->
                                        Text(formatMoney(v, c), color = if (cust) t.teal else t.rust, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                if (all.isEmpty() && q.isEmpty()) item {
                    // nothing recorded yet: the empty line follows the side the add chips are set to
                    Text(if (newSide == Side.RECEIVABLE) S.emptyCustomers else S.emptySuppliers, color = t.textSecondary)
                }
            }
            if (cashbookEnabled && onCashKind != null) {
                Text(S.newTxCashSection, color = t.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.diag("cash"))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SoftButton(S.cashIncomeWord, "kind_cash_income", Modifier.weight(1f)) { onCashKind(app.qayyid.data.CashKind.INCOME) }
                    SoftButton(S.cashExpenseWord, "kind_cash_expense", Modifier.weight(1f)) { onCashKind(app.qayyid.data.CashKind.EXPENSE) }
                }
            }
        }
    }
}
