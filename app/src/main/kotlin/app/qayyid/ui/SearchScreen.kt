package app.qayyid.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.qayyid.export.StatementCsv
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.P
import app.qayyid.S
import app.qayyid.data.Snapshot
import app.qayyid.domain.BookSearch
import app.qayyid.domain.PersonSearch
import app.qayyid.domain.Side
import app.qayyid.domain.amountText

/**
 * The search screen's three role chips, in the words of the book being searched.
 *
 * Work ledger: customers and suppliers. Personal ledger: «عليهم دين» and «لهم دين», the same words the personal party tabs use (P.debtors,
 * P.creditors), because the personal book names the two sides by the debt and never as customers and suppliers. The ids are the test tags and
 * do not change with the mode: the same control, the same filter, a different word.
 */
internal fun searchRoleChips(personal: Boolean): List<Triple<String, app.qayyid.domain.Side?, String>> = listOf(
    Triple("all", null, S.searchRoleAll),
    Triple("customers", app.qayyid.domain.Side.RECEIVABLE, if (personal) P.debtors else S.customers),
    Triple("suppliers", app.qayyid.domain.Side.PAYABLE, if (personal) P.creditors else S.suppliers),
)

/**
 * «البحث»: one destination that finds a party by name or phone and shows what is still open for the parties it found.
 *
 * The count and the amounts answer two different questions, and the screen keeps them apart on purpose:
 * - The amount lines are open amounts of the parties displayed, one line per currency and direction.
 *   Nothing is added across currencies: a minor unit of one is not a minor unit of another, so a single figure over the
 *   whole book would be a number that means nothing.
 *
 * What an open amount is here: the money still owed on that side, from the ledger's own FIFO spread (Snapshot.openDebts),
 * not the net balance. The two differ exactly where it matters: a customer with a 500 bill and 600 of credit held has a net
 * of -100 and still owes 500, and a screen that showed the net would say he owes nothing.
 *
 * A party open in both directions is one party: it counts once, and it appears on both direction lines. The two sides are
 * never netted against each other, because netting them hides money the merchant entered.
 *
 * Archived parties are not shown: every other people list in the app hides them (Screens.kt:1416 partiesOf, PeopleScreen.kt:65),
 * and opening one from here would land on a profile the rest of the app keeps out of the way.
 */
@Composable
fun SearchScreen(
    snap: Snapshot,
    onOpenParty: (partyId: String, side: Side) -> Unit,
    onAddParty: (side: Side) -> Unit,
    personal: Boolean = false,
    /** Opens one record found by the search. Default does nothing, so a caller that only needs the people list is unchanged. */
    onOpenEntry: (entryId: String) -> Unit = {},
) {
    // Empty query and null side: null means All. Both survive a rotation.
    var query by rememberSaveable { mutableStateOf("") }
    var role by rememberSaveable { mutableStateOf<Side?>(null) }
    // The status filter for the records below, also survived: a search the merchant set up should not reset because the phone rotated.
    var status by rememberSaveable { mutableStateOf(BookSearch.Status.ANY) }

    val rows = remember(snap, query, role) { searchRows(snap, query, role) }
    val totals = remember(rows) { openTotals(rows) }
    // The records the same query finds: the merchant's own words on an entry, an exact amount, or a date, narrowed by the status
    // chips under the role chips. Empty query means no records at all, because a book-wide list of every entry is the ledger, not a
    // search. The rule itself is domain BookSearch plus the status reading in SearchRecords.kt, both tested on a plain JVM.
    val recordHits = remember(snap, query, status) { searchRecordHits(snap, query, status) }
    val colours = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize().testTag("search_screen")) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(S.search, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 4.dp).testTag("search_query"),
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // A role filter, not a balance filter: the parties it keeps are the ones that carry that role, whatever they owe.
            // The words come from the mode: the personal book names its two sides by the debt, not as customers and suppliers, and the chips
            // were the last place in it that still said «العملاء» and «الموردون».
            searchRoleChips(personal).forEach { (id, side, label) ->
                val selected = role == side
                FilterChip(
                    selected = selected,
                    onClick = { role = side },
                    label = { Text(label, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("search_role_" + id),
                )
            }
        }
        // The status chips: which of the records found are shown. They filter the records only, never the people under them, because
        // a party is not cancelled - his entry is. Shown only when a query can find records at all, so an empty search screen does not
        // carry a filter that has nothing to act on.
        if (query.isNotBlank()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                searchStatusChips().forEach { (id, st, label) ->
                    val selected = status == st
                    FilterChip(
                        selected = selected,
                        onClick = { status = st },
                        label = { Text(label, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("search_status_" + id),
                    )
                }
            }
        }
        // Adding a person is permanent here: the bar no longer carries a customers tab and a suppliers tab, so «بحث» owns the
        // way to add one and must not be a dead end when the search finds nobody. Visible under every role filter, including
        // All, and it passes the selected filter's side (receivable under All).
        Text(
            if (personal) P.newPerson else S.addParty,
            color = colours.primary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("search_add_party")
                .clickable { onAddParty(role ?: Side.RECEIVABLE) }
                .padding(horizontal = 16.dp, vertical = 6.dp),
        )
        // No count line: «عدد الأطراف» confused the owner (his words, twice, 13 Dec 2026), so the label and the number are gone
        // and the list speaks for itself. The amounts stay: they are the open amounts of the parties shown, one line per currency
        // and direction, never summed.
        if (totals.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                totals.forEach { line ->
                    Text(
                        directionWord(line.side) + " · " + amountToken(line.minor, line.currency),
                        color = colours.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                }
            }
        }
        LazyColumn(
            // The screen's own tag for its results, so a case can scroll a row into view without borrowing the old list's name:
            // a helper that points at a tag which is not there can pass because a row happened to be composed, which proves nothing.
            Modifier.fillMaxWidth().weight(1f).testTag("search_results"),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // The records first: an entry the query finds is what the merchant was hunting, and the people whose name it matched are
            // the context around it. The heading only exists when there is something under it.
            if (recordHits.isNotEmpty()) {
                item { Text(S.searchRecords, color = colours.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                items(recordHits, key = { "entry_" + it.id }) { hit ->
                    val party = hit.partyName
                    Column(
                        Modifier.fillMaxWidth().testTag("search_entry_" + hit.id).clickable { onOpenEntry(hit.id) }.padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(party, color = colours.onSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(StatementCsv.dateText(hit.date) + " · " + amountToken(hit.amountMinor, hit.currency), color = colours.onSurface, fontSize = 13.sp)
                        if (hit.words.isNotBlank()) {
                            Text(hit.words, color = colours.onSurfaceVariant, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (rows.isEmpty()) {
                item {
                    // Only the sentence: adding is a permanent action at the top of this screen, not something that appears once a
                    // search finds nobody. Two add affordances on one screen would also be one too many.
                    // A sentence that names a filter may only appear when one is set. With nothing typed and no role chosen the
                    // list is the whole book, so an empty one means the book has no people yet: naming a filter the person never
                    // set sent him looking for a control to clear that was not there.
                    Text(
                        if (query.isNotBlank() || role != null) S.noMatchingParties else S.noPeopleYet,
                        color = colours.onSurfaceVariant,
                        fontSize = 14.sp,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    )
                }
            }
            items(rows, key = { it.id }) { row ->
                // The side this row opens on is the party's own role, never the amount: under All a party that is only a
                // supplier opens on the payable side even when nothing is open there.
                val side = sideFor(row.isCustomer, row.isSupplier, role)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .testTag("search_party_" + row.id)
                        .clickable { onOpenParty(row.id, side) }
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(row.name, color = colours.onSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    // The personal book says a person is neither a customer nor a supplier (PeopleScreen), so its rows carry
                    // no role word; the business book's rows do, because there the two roles are what the list is about.
                    if (!personal) {
                        Text(roleWord(row.isCustomer, row.isSupplier), color = colours.onSurfaceVariant, fontSize = 11.5.sp)
                    }
                    row.phone?.let { Text(isolate(it), color = colours.onSurfaceVariant, fontSize = 11.5.sp) }
                    row.lines.forEach { line ->
                        Text(
                            directionWord(line.side) + " · " + amountToken(line.minor, line.currency),
                            color = colours.onSurface,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    // A party with a history and nothing open is settled, and the app already has that word. Without it, a
                    // settled party and a party with no activity on this side looked identical: name, role, phone, nothing else.
                    if (row.settled) {
                        Text(S.filterSettled, color = colours.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.testTag("search_settled_" + row.id))
                    }
                }
            }
        }
    }
}

/** One open amount: a currency and a direction, in that currency's own minor units. */
// internal, not private: openTotals is internal now so the rule can be tested off-device, and an internal function cannot expose a
// private-in-file type (run 49355249814: "'internal' exposes its 'private-in-file' return type").
internal data class OpenLine(val currency: String, val side: Side, val minor: Long)

/** One party as this screen shows it: who it is, what roles it carries, and what is still open. */
// internal for the same reason as OpenLine: searchRows is internal and both its parameter and its return type name SearchRow.
internal data class SearchRow(
    val id: String,
    val name: String,
    val phone: String?,
    val isCustomer: Boolean,
    val isSupplier: Boolean,
    val lines: List<OpenLine>,
    /** Has entries and nothing open: the app's own word for that is «مسدّد». */
    val settled: Boolean,
)

/**
 * The parties this screen displays: role filter first, then the name-or-phone search, both applied together.
 *
 * Every open amount the party has is read, whichever role filter is showing: the filter decides who is in the list, not what a
 * row is allowed to say. Reading only the filtered side hid real money - a party who is both, with everything open on the other
 * side, showed the role words «عميل ومورد» and then no amount at all, which reads as nothing owed either way. A party with nothing
 * open anywhere still comes back, with no lines: the count rule says it counts, and the row says «مسدّد» when it has a history.
 *
 * The currencies looped over are the book's enabled ones (Snapshot.currencies), the same list the two people lists read. No
 * open amount can hide behind a switched-off currency: a currency that holds ledger rows cannot be disabled
 * (LedgerRepository.disableCurrency refuses with CurrencyInUse).
 */
internal fun searchRows(snap: Snapshot, query: String, role: Side?): List<SearchRow> {
    // Both directions, always. The role filter is above this: it chose the parties, not the amounts.
    val sides = listOf(Side.RECEIVABLE, Side.PAYABLE)
    // Who has a history at all, so a settled party can say «مسدّد» instead of looking like a party with nothing on it. History
    // means an entry that still stands: a party whose only entry was reversed never paid anything, and telling the merchant it is
    // «مسدّد» would be saying a cancelled debt was settled. Both sets come from the entries already in the snapshot, so this is two
    // passes over a list in memory rather than a query per row.
    val reversedIds = snap.entries.mapNotNullTo(HashSet()) { it.reversesEntryId }
    val withEntries = snap.entries.asSequence()
        .filter { it.type != "REVERSAL" && it.id !in reversedIds }
        .mapTo(HashSet()) { it.partyId }
    return snap.parties
        .asSequence()
        .filter { it.archivedAt == null }
        .filter { role == null || (if (role == Side.RECEIVABLE) it.isCustomer else it.isSupplier) }
        .filter { PersonSearch.matches(it.name, it.phone, query) }
        .map { p ->
            val lines = ArrayList<OpenLine>(4)
            for (side in sides) {
                // The app's one currency order (currencyOrder), not the stored order: this screen reads money like every other.
                for (currency in currencyOrder(snap.currencies, snap.currencyUsage)) {
                    val open = snap.openDebts(p.id, side, currency).sumOf { it.second }
                    if (open > 0L) lines += OpenLine(currency, side, open)
                }
            }
            SearchRow(p.id, p.name, p.phone, p.isCustomer, p.isSupplier, lines, lines.isEmpty() && p.id in withEntries)
        }
        .sortedWith(compareByDescending<SearchRow> { it.lines.isNotEmpty() }.thenBy { it.name }.thenBy { it.id })
        .toList()
}

/** The amount lines under the count: one per currency and direction, added only across the parties already displayed. */
internal fun openTotals(rows: List<SearchRow>): List<OpenLine> {
    val sums = LinkedHashMap<Pair<String, Side>, Long>()
    for (row in rows) for (line in row.lines) {
        val key = line.currency to line.side
        sums[key] = (sums[key] ?: 0L) + line.minor
    }
    // Sorted by the app's currency order, not by the currency code: the totals under the count are read in the same order as every other
    // money list, and ISO order put EUR above SAR.
    val order = currencyOrder(sums.keys.map { it.first }.distinct())
    return sums.map { (key, value) -> OpenLine(key.first, key.second, value) }
        .filter { it.minor > 0L }
        .sortedWith(compareBy<OpenLine> { order.indexOf(it.currency) }.thenBy { it.side })
}

/**
 * The side a tapped row opens on, from the party's flags and the filter, never from the amounts: Customers is the
 * receivable side, Suppliers the payable side, and under All a party that is only a supplier opens on the payable side
 * while every other case opens on the receivable side.
 */
private fun sideFor(isCustomer: Boolean, isSupplier: Boolean, role: Side?): Side = when (role) {
    Side.RECEIVABLE -> Side.RECEIVABLE
    Side.PAYABLE -> Side.PAYABLE
    null -> if (isSupplier && !isCustomer) Side.PAYABLE else Side.RECEIVABLE
}

/** The app's own pair for the two directions: he owes me, I owe him. */
private fun directionWord(side: Side): String = if (side == Side.RECEIVABLE) "عليه دين" else "له دين"

/** The business book's role words for one party. */
private fun roleWord(isCustomer: Boolean, isSupplier: Boolean): String = when {
    isCustomer && isSupplier -> "عميل ومورد"
    isSupplier -> "مورد"
    else -> "عميل"
}

/**
 * An amount and its currency code as one left-to-right island, so neither drifts inside an Arabic line. The digits are the
 * app's own amount rule ([amountText], which the ui formatters wrap), so the currency's decimals are never guessed here; the
 * code is the ISO one, because a line has to say which currency it is in without the reader decoding a short name.
 */
private fun amountToken(minor: Long, currency: String): String = isolate(amountText(minor, currency) + " " + currency)

// The app already has isolate in this package (Format.kt:193), so this file uses it rather than declaring a second one; two
// top-level functions of the same name in one package do not compile.
