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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.focus.focusRequester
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
 * When the chooser has set a side, the results keep that side. Without a preset, a person with both roles appears
 * once per side. The amount screen asks whether this is a debt or a payment.
 *
 * The picker picks a person, and the only movement it can start from here is a debt: «إضافة دين», which offers «دين لك» and
 * «دين عليك» and sets the side the row will write. The same row in both books. Income and expense are not on this screen at all -
 * the four-way chooser decided the type before it was reached, and a cash row here asked the same question twice (Hameed,
 * 12 Dec 2026: «شيل المصروف والمدخول إذا كان موجود، في هذه الصفحة» and «في التجاري تحدد أيضاً»).
 */
@Composable
fun NewTxScreen(
    snap: Snapshot,
    onPicked: (debt: Boolean, partyId: String, side: Side) -> Unit,
    onAddNamed: (name: String, side: Side, debt: Boolean, onFail: () -> Unit) -> Unit,
    onAddByPhone: (side: Side, phone: String) -> Unit,
    onBack: () -> Unit,
    /**
     * The side the new-transaction chooser already settled, so the person picker opens on it. Null keeps the old default.
     * The chips stay on screen either way: this sets where they start, it does not take the choice away.
     */
    presetSide: Side? = null,
) {
    val t = LocalTokens.current
    val personal = isPersonalBook()
    var query by remember { mutableStateOf("") }
    // «إضافة دين» opens the two directions. It is drawn in BOTH books (the owner: «في التجاري تحدد أيضاً»); an earlier
    // comment here claimed the business book had no such row, and the code was right, so the comment is what changed.
    var askDirection by rememberSaveable { mutableStateOf(false) }
    val searchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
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
        // One scroll area for the whole body, and nothing weighted inside it. A weighted results list under fixed siblings is
        // the shape that bit us: when the search field, the role chips and the add row together are taller than the window
        // (which is what the keyboard does on a 320x640 screen), Column gives the weighted child zero height, the rows are
        // composed and in the semantics tree but never placed, and nothing can tap them - not a test, not a finger. Here the
        // only child of the Column is this scroll, so it takes whatever is left and can never be squeezed out by a sibling.
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query, { query = it }, placeholder = { Text(S.pickPerson) }, singleLine = true,
                leadingIcon = { SearchGlyph(t.textSecondary) }, shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().focusRequester(searchFocus).testTag("person_search"))
            // Keep the side chips under the search field even when the matching role makes the add row disappear.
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
            // Keep the matching people ahead of the add action in one scroll area. With the keyboard up, a fixed add
            // row between the search controls and the results can leave the results with no height on a small screen.
            // The floor is the guard in one line: even with no rows the results area keeps its place, and it can never be
            // collapsed to nothing by content above it because there is no weighted measure left to divide.
            Column(Modifier.fillMaxWidth().heightIn(min = 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                // Offer to add only when the name is missing on this side, after existing matches.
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
                if (all.isEmpty() && q.isEmpty()) {
                    // nothing recorded yet: the empty line follows the side the add chips are set to
                    Text(if (personal) (if (newSide == Side.RECEIVABLE) P.emptyDebtors else P.emptyCreditors) else if (newSide == Side.RECEIVABLE) S.emptyCustomers else S.emptySuppliers, color = t.textSecondary)
                }
            }
            // The only thing this screen can add from here is a debt, and it asks which way it goes, in the owner's words:
            // «دين لك» or «دين عليك» (his words of 15 Dec 2026), which set the side the row will write. The same row in both books (Hameed, 12 Dec 2026:
            // «في التجاري تحدد أيضاً»). Income and expense are not here at all: they live in the chooser and in the cashbook.
            // The direction only exists for the add row, and the add row only exists once something is typed. Shown on an
            // empty search it read as a control that set the direction and did nothing (Fateh, 13 Dec 2026): with no name
            // there is nobody to add, so there is no direction to choose. The query emptying takes it away again.
            if (askDirection && q.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SoftButton(S.pickerDebtForMe, "picker_debt_for_me", Modifier.weight(1f)) {
                        newSideName = Side.RECEIVABLE.name
                        askDirection = false
                    }
                    SoftButton(S.pickerDebtOnMe, "picker_debt_on_me", Modifier.weight(1f)) {
                        newSideName = Side.PAYABLE.name
                        askDirection = false
                    }
                }
            } else {
                // Always drawn, because the row is the way in and a control that appears only sometimes is a control nobody
                // finds. With nothing typed it advances visibly: the caret goes to the search field, which is the thing that has
                // to happen before a direction can mean anything (Fateh's point, and the picker tests that expect the row to be
                // there from the moment the screen opens).
                SoftButton(S.pickerAddDebt, "picker_add_debt", Modifier.fillMaxWidth()) {
                    if (q.isBlank()) runCatching { searchFocus.requestFocus() } else askDirection = true
                }
            }
        }
    }
}
