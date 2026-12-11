package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.P
import app.qayyid.S
import app.qayyid.data.Snapshot
import app.qayyid.domain.PersonSearch
import app.qayyid.domain.Side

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
    /**
     * The side the new-transaction chooser already settled, so the person picker opens on it. Null keeps the old default.
     * The chips stay on screen either way: this sets where they start, it does not take the choice away.
     */
    presetSide: Side? = null,
) {
    val t = LocalTokens.current
    val personal = isPersonalBook()
    var query by remember { mutableStateOf("") }
    // The side he taps survives a recreation (a font change, dark mode, the system language): a restore must not put the
    // picker back on the side the route carried and lose the one he chose. Kept by name because that is what a saved state
    // holds, and read back through the enum so a name this build does not know falls back to the route's side rather than
    // leaving the picker with no side at all.
    var newSideName by rememberSaveable(presetSide) { mutableStateOf((presetSide ?: Side.RECEIVABLE).name) }
    val newSide = Side.entries.firstOrNull { it.name == newSideName } ?: (presetSide ?: Side.RECEIVABLE)
    var busy by remember { mutableStateOf(false) }
    val q = query.trim()
    // archived people are not offered, and a person with neither role is not a party for this screen
    val all = snap.parties.filter { it.archivedAt == null && (it.isCustomer || it.isSupplier) }
    // The order this screen needs: the people he actually deals with first - anyone with an open bill on this side - and then
    // everyone else by name. The list used to come in the database's own order, creation order, so a shop that had traded for a
    // year was offered its first eight customers rather than the ones it is currently working with.
    val ordered = remember(all, snap, newSide) {
        all.map { p ->
            val open = snap.currencies.any { c -> snap.openDebts(p.id, newSide, c).sumOf { it.second } > 0L }
            p to (if (open) 1 else 0)
        }.sortedWith(compareByDescending<Pair<app.qayyid.database.PartyEntity, Int>> { it.second }.thenBy { it.first.name })
    }
    val matches = ordered.filter { PersonSearch.matches(it.first.name, it.first.phone, q) }.map { it.first }
    // The eight-row cap belongs to browsing, not to searching. A person he typed a name for must always be reachable: with the
    // cap applied to a search too, the new order could rank his own customer out of the list he had just searched for.
    val shown = if (q.isEmpty()) matches.take(8) else matches
    val digits = PersonSearch.digits(q)
    val numeric = digits.isNotEmpty() && digits.length == PersonSearch.normalize(q).replace(" ", "").replace("+", "").replace("-", "").length
    // Checked per side, not across both: a shop can have a customer X and a supplier X, and the old per-side flow let both
    // be added. A name that exists only in the other role still offers the add for this side; the same name on this side
    // does not, so the same person is never recorded twice on one side.
    val exactOnSide = all.any {
        PersonSearch.sameName(it.name, q) &&
            (if (newSide == Side.RECEIVABLE) it.isCustomer else it.isSupplier)
    }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.newTx.removePrefix("＋ "), onBack)
        Column(Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query, { query = it }, placeholder = { Text(S.pickPerson) }, singleLine = true,
                leadingIcon = { SearchGlyph(t.textSecondary) }, shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().testTag("person_search"))
            // The side for a new person, and the add itself, sit in a fixed block right under the field, never inside the
            // scrolling results: a control needed to go on must not depend on how many rows happen to be listed, and the
            // chips cannot live inside the add row or they vanish exactly when they are needed to switch sides.
            if (q.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(newSide == Side.RECEIVABLE, { newSideName = Side.RECEIVABLE.name }, label = { Text(if (personal) P.kindDebtor else S.kindCustomer) },
                        shape = RoundedCornerShape(12.dp), colors = qChipColors(), border = qChipBorder(newSide == Side.RECEIVABLE),
                        modifier = Modifier.testTag("new_side_customer"))
                    FilterChip(newSide == Side.PAYABLE, { newSideName = Side.PAYABLE.name }, label = { Text(if (personal) P.kindCreditor else S.kindSupplier) },
                        shape = RoundedCornerShape(12.dp), colors = qChipColors(), border = qChipBorder(newSide == Side.PAYABLE),
                        modifier = Modifier.testTag("new_side_supplier"))
                }
            }
            // inline add: offered once something is typed and this side does not already have that name
            if (q.isNotEmpty() && !exactOnSide) {
                Row(
                    Modifier.fillMaxWidth().border(2.dp, t.navy, RoundedCornerShape(14.dp)).clickable(enabled = !busy) {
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
                        else (if (personal) P.addNewPersonNamed else if (newSide == Side.RECEIVABLE) S.addNewCustomerNamed else S.addNewSupplierNamed) + " \"" + q + "\"",
                        color = t.navy, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    )
                }
            }
            // At most eight rows, so this is a plain scrollable column rather than a lazy list. A lazy list disposes the items
            // that leave the viewport, and on this screen the inline add row above takes height from the list every time the side
            // flips: an item disposed while its re-measure is still pending leaves Compose reporting a pending measure for ever,
            // and anything waiting for the UI to be idle then waits until it is killed. Eight rows never needed the recycling.
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // The list is cut at eight, so it says so: the count of what is shown over what matched, beside the same
                // heading, with no new sentence invented.
                // Eight rows at most, and the line says so: "8/30" against what matched, not against the whole book, because a
                // search that matched three must not read as three out of thirty. No new sentence: the ratio is the existing one.
                if (shown.isNotEmpty()) Text(
                    if (matches.size > shown.size) S.suggestions + " " + isolate(shown.size.toString() + "/" + matches.size.toString()) else S.suggestions,
                    color = t.textSecondary, fontSize = 13.sp, modifier = Modifier.testTag("newtx_suggestions"),
                )
                shown.forEach { p ->
                    // The side this row will write. When the chooser already asked for one, that is the side, whatever roles
                    // the party holds today: a customer chosen under «عليك دين» is written on the payable side and gains the
                    // supplier role with the row (Store.addDebt/addPayment -> recordDebt/recordPayment, grantMissingRole).
                    // Building the sides from the party's roles instead is what silently turned «عليك دين» into a debt owed
                    // to the shop (Hameed, 12 Dec 2026). Opened without a preset, a person who is both still gets one row per
                    // side, never a guess.
                    val sides = presetSide?.let { listOf(it) } ?: listOfNotNull(
                        if (p.isCustomer) Side.RECEIVABLE else null,
                        if (p.isSupplier) Side.PAYABLE else null,
                    ).ifEmpty { listOf(Side.RECEIVABLE) }
                    // two separate records can share a name (a customer X and a supplier X); the row tag carries the side
                    // whenever the name alone would not be unique, so no two rows ever answer to the same tag
                    val sameName = all.any { it.id != p.id && PersonSearch.sameName(it.name, p.name) }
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
                                    // Always: the row says which side it will write. Drawn only for a mixed or two-sided row before,
                                    // which is exactly how a substituted side stayed invisible (Hameed, 12 Dec 2026).
                                    Text(if (personal) (if (cust) P.kindDebtor else P.kindCreditor) else if (cust) S.kindCustomer else S.kindSupplier, color = t.textSecondary, fontSize = 12.sp)
                                    val bals = snap.balances(p.id, sd)
                                    largestBalanceRow(bals)?.let { (c, v) ->
                                        // Deliberately plain, not formatMoneyEquivalent: this is the screen where the merchant picks
                                        // the currency and types the amount, and a second converted figure beside each balance
                                        // competes with the number about to be entered. Do not wrap this as a tidy-up.
                                        // The figure is a magnitude with the row's own word beside it, never a minus sign: the word
                                        // is the same one the party list uses for that side, so the two screens agree.
                                        Text(rowWithWord(balanceWords(sd, v, personal), formatMinor(app.qayyid.export.Unsigned.magnitude(v), c)) + " " + S.currencyShort(c),
                                            color = if (cust) t.teal else t.rust, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    }
                                    // The net of the two sides in the currency the other side stands in most, in the same words the
                                    // profile and the Home net card use: this is where he chooses, so it is where the two sides are
                                    // hardest to keep straight. One line, because the row has one figure of its own.
                                    val otherSd = if (sd == Side.RECEIVABLE) Side.PAYABLE else Side.RECEIVABLE
                                    largestBalanceRow(snap.balances(p.id, otherSd))?.let { (oc, ov) ->
                                        val net = snap.balance(p.id, sd, oc) - ov
                                        Text(S.netLabel + " " + rowWithWord(netRowWord(net), formatMinor(app.qayyid.export.Unsigned.magnitude(net), oc) + " " + S.currencyShort(oc)),
                                            color = t.textSecondary, fontSize = 11.sp, modifier = Modifier.testTag("person_net_" + p.id))
                                    }
                                    // The same line his profile carries: one figure is shown here, so the row says when there
                                    // is more than one currency behind it instead of hiding the others.
                                    if (bals.size > 1) {
                                        Text(S.currenciesCount(bals.size.toLong()), color = t.textSecondary, fontSize = 11.sp,
                                            maxLines = 1, softWrap = false, modifier = Modifier.testTag("person_curs_" + p.id))
                                    }
                                }
                            }
                        }
                    }
                }
                if (all.isEmpty() && q.isEmpty()) {
                    // nothing recorded yet: the empty line follows the side the add chips are set to
                    Text(if (personal) (if (newSide == Side.RECEIVABLE) P.emptyDebtors else P.emptyCreditors) else if (newSide == Side.RECEIVABLE) S.emptyCustomers else S.emptySuppliers, color = t.textSecondary)
                }
            }
            if (cashbookEnabled && onCashKind != null) {
                Text(S.newTxCashSection, color = t.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SoftButton(S.cashIncomeWord, "kind_cash_income", Modifier.weight(1f)) { onCashKind(app.qayyid.data.CashKind.INCOME) }
                    SoftButton(S.cashExpenseWord, "kind_cash_expense", Modifier.weight(1f)) { onCashKind(app.qayyid.data.CashKind.EXPENSE) }
                }
            }
        }
    }
}
