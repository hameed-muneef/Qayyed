package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.P
import app.qayyid.S
import app.qayyid.data.Snapshot
import app.qayyid.domain.Side

/**
 * «الأشخاص»: the personal book's one people list (owner's words, 12 Dec 2026).
 *
 * The business book keeps its two sides as two lists, because a customer and a supplier are different things to a shop. In a
 * personal book a person is neither, and the direction of the money is not what the list is about, so there is one list and
 * every person is in it.
 *
 * Everything the two side lists carry is here, because leaving it behind would strand it: search across everyone, the status
 * filter in the owner's own words («عليه دين»، «له دين»، «الحساب مصفى»), the order, the one-currency view with the currency
 * chip that turns it on, and «إضافة شخص». A person settled to zero is in this list too: «الديون» only lists open amounts, so
 * this is the one place a settled person is still reachable.
 *
 * The two sides are never netted against each other in a row: a person who owes 2,000 and is owed 2,000 has two open amounts,
 * and showing «الحساب مصفى» over them would hide money the person entered.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PeopleScreen(snap: Snapshot, onAdd: () -> Unit, onParty: (String, Side) -> Unit, onSearchFocus: (Boolean) -> Unit = {}) {
    val t = LocalTokens.current
    var query by remember { mutableStateOf("") }
    // all, owes (he owes me), owed (I owe him), settled
    var filter by remember { mutableStateOf("all") }
    var sort by remember { mutableStateOf("recent") }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onSearchFocus(false) } }
    val all = snap.parties.filter { it.archivedAt == null }
    fun balancesOf(id: String, sd: Side) = snap.balances(id, sd).filter { it.second != 0L }
    fun owes(id: String) = snap.balances(id, Side.RECEIVABLE).any { it.second != 0L }
    fun owed(id: String) = snap.balances(id, Side.PAYABLE).any { it.second != 0L }
    // The order this screen needs: the people with something open first, then everyone else by name, which is the same shape the
    // side lists use. The filter and the search run over that order.
    val ordered = remember(all, snap) {
        all.map { p -> p to (if (snap.balances(p.id, Side.RECEIVABLE).any { it.second != 0L } || snap.balances(p.id, Side.PAYABLE).any { it.second != 0L }) 1 else 0) }
            .sortedWith(compareByDescending<Pair<app.qayyid.database.PartyEntity, Int>> { it.second }.thenBy { it.first.name })
    }
    // «آخر حركة» per person, read once for the whole list from the ledger's own rule (Snapshot.lastMovementDate): the newest effective
    // date of any live movement, where a reversal counts on its own date and the row it reverses stops counting. Computed here rather
    // than inline so the sort does not walk the ledger once per comparison.
    val lastMove = remember(snap) { snap.parties.associate { it.id to snap.lastMovementDate(it.id).orEmpty() } }
    val shown = remember(ordered, query, filter, sort, snap) {
        val q = ordered.filter { (p, _) -> app.qayyid.domain.PersonSearch.matches(p.name, p.phone, query) }
        val f = q.filter { (p, _) ->
            when (filter) {
                "owes" -> owes(p.id)
                "owed" -> owed(p.id)
                "settled" -> !owes(p.id) && !owed(p.id)
                else -> true
            }
        }
        when (sort) {
            "name" -> f.sortedBy { it.first.name }
            // «الأحدث حركة» is the newest movement, not "has something open then alphabetical": the label promised a rule the screen
            // did not apply. A person with no movement sorts last, and two on the same day fall back to their names.
            "recent" -> f.sortedWith(
                compareByDescending<Pair<app.qayyid.database.PartyEntity, Int>> { (p, _) -> lastMove[p.id].orEmpty() }
                    .thenBy { it.first.name },
            )
            // «الأعلى دينًا» ranks inside one currency or not at all. Two currencies are never compared: a minor unit of one is not a
            // minor unit of another, and the old sort ranked raw minor units of every currency against each other, so 1,000 YER
            // outranked 500 USD. A single currency exists on this screen only when the person turned the one-currency view on, and
            // then the row itself shows that currency's figure; with the list on all currencies there is no honest ranking by
            // amount, so the list keeps the open-first order and the sort chip changes nothing.
            "amount" -> {
                val base = OneCurrencyView.base
                if (base == null) f
                else f.sortedWith(
                    compareByDescending<Pair<app.qayyid.database.PartyEntity, Int>> { (p, _) ->
                        listOf(Side.RECEIVABLE, Side.PAYABLE).maxOf { sd ->
                            val (sum, _) = totalInBase(balancesOf(p.id, sd), base)
                            kotlin.math.abs(sum)
                        }
                    }.thenBy { it.first.name },
                )
            }
            else -> f
        }
    }.map { it.first }
    Column(Modifier.fillMaxSize()) {
        TopBar(P.people, null)
        if (all.isEmpty()) {
            // The one-currency control is a mode indicator, not a data row: it stays on the empty list so a person who turned the
            // view on can see that it is on, and turn it off, before there is anything to count.
            if (snap.activeCurrencies().isNotEmpty()) OneCurrencyChip(snap.activeCurrencies(), "one_currency_people")
            EmptyState(P.emptyHome, P.addFirstPerson, "add_party") { onAdd() }
            return@Column
        }
        OutlinedTextField(query, { query = it }, placeholder = { Text(S.search, color = t.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true,
            leadingIcon = { SearchGlyph(t.textSecondary) }, shape = RoundedCornerShape(16.dp),
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                focusedBorderColor = t.navy, unfocusedBorderColor = t.border, focusedContainerColor = t.surface, unfocusedContainerColor = t.surface),
            modifier = Modifier.fillMaxWidth().padding(16.dp, 10.dp, 16.dp, 4.dp).testTag("people_search").onFocusChanged { onSearchFocus(it.isFocused) })
        // Four short labels wrap onto a second line rather than scrolling sideways: a sideways row put «الحساب مصفى» half off the screen
        // edge, which reads as a missing filter rather than as a row to swipe.
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Every label here is one of his own: «عليه دين» and «له دين» are the pair the personal book already uses for the two
            // directions, «الحساب مصفى» is his word for a balance of exactly zero, and «الكل» is the existing show-all.
            val filters = listOf("all" to S.filterAll, "owes" to P.kindDebtor, "owed" to P.kindCreditor, "settled" to P.settledAccount)
            filters.forEach { (id, label) ->
                val sel = filter == id
                FilterChip(selected = sel, onClick = { filter = id },
                    label = { Text(label, fontSize = 12.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium) },
                    shape = RoundedCornerShape(10.dp), colors = qChipColors(), border = qChipBorder(sel),
                    modifier = Modifier.testTag("people_filter_" + id))
            }
        }
        LazyRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val sorts = listOf("recent" to S.sortRecent, "amount" to S.sortHighestDebt, "name" to S.sortAlpha)
            items(sorts) { (id, label) ->
                val sel = sort == id
                Box(Modifier.background(if (sel) t.lavTint else Color.Transparent, RoundedCornerShape(8.dp))
                    .border(1.dp, if (sel) t.navy else t.border, RoundedCornerShape(8.dp))
                    .clickable { sort = id }.padding(horizontal = 10.dp, vertical = 5.dp)) {
                    Text(label, color = if (sel) t.navy else t.textSecondary, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
        LazyColumn(Modifier.weight(1f).testTag("people_list"), contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp, 4.dp, 20.dp, 76.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (snap.activeCurrencies().isNotEmpty()) item(key = "one_currency_line") {
                OneCurrencyChip(snap.activeCurrencies(), "one_currency_people", bare = true, compact = true)
            }
            if (shown.isEmpty()) item {
                Card {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(S.noMatchingParties, color = t.textSecondary, fontSize = 14.sp)
                        if (filter != "all" || query.isNotBlank()) SoftButton(S.periodShowAll, "reset_people_filter") { filter = "all"; query = "" }
                    }
                }
            }
            items(shown, key = { it.id }) { p ->
                // Which way this person stands, for the profile's own words. A person with nothing open opens on the receivable side,
                // where the profile shows both sides anyway.
                val openRec = snap.balances(p.id, Side.RECEIVABLE).any { it.second != 0L }
                val rowSide = if (openRec) Side.RECEIVABLE else Side.PAYABLE
                Row(Modifier.fillMaxWidth().softCard(t, 20).clickable { onParty(p.id, rowSide) }
                    .padding(horizontal = 16.dp, vertical = 12.dp).testTag("person_row_" + p.name),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(p.name.take(1), t.lavTint, t.lav, 44)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(p.name, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        p.phone?.let { Text(isolate(it), color = t.textSecondary, fontSize = 12.sp) }
                    }
                    Column(Modifier.widthIn(max = 128.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val oneBase = OneCurrencyView.base
                        if (!owes(p.id) && !owed(p.id)) {
                            Text(P.settledAccount, color = t.textSecondary, fontSize = 13.sp)
                        } else if (oneBase != null) {
                            for (sd in listOf(Side.RECEIVABLE, Side.PAYABLE)) {
                                val (sum, missing) = totalInBase(balancesOf(p.id, sd), oneBase)
                                if (sum != 0L) FitAmountText(rowWithWord(balanceWords(sd, sum, true), formatMoney(app.qayyid.export.Unsigned.magnitude(sum), oneBase)),
                                    if (sd == Side.RECEIVABLE) t.teal else t.rust, 17f, FontWeight.ExtraBold, Modifier.fillMaxWidth())
                                if (missing.isNotEmpty()) Text(S.noRateShort, color = t.textSecondary, fontSize = 11.sp, maxLines = 2)
                            }
                        } else {
                            // One line per side per currency, never one side's credit netted against the other's debt.
                            for (sd in listOf(Side.RECEIVABLE, Side.PAYABLE)) {
                                for ((c, v) in balancesOf(p.id, sd)) {
                                    FitAmountText(rowWithWord(balanceWords(sd, v, true), formatMoneyEquivalent(app.qayyid.export.Unsigned.magnitude(v), c)),
                                        if (sd == Side.RECEIVABLE) t.teal else t.rust, 17f, FontWeight.ExtraBold, Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                    Text("‹", color = t.textSecondary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(20.dp, 4.dp, 20.dp, 84.dp)) { // 84dp bottom: clears the floating "new transaction" button
            BigButton(P.newPerson, "add_party", Modifier.fillMaxWidth()) { onAdd() }
        }
    }
}
