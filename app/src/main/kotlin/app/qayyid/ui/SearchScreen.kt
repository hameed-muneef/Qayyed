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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.P
import app.qayyid.S
import app.qayyid.data.Snapshot
import app.qayyid.domain.PersonSearch
import app.qayyid.domain.Side
import app.qayyid.domain.amountText

/**
 * «البحث»: one destination that finds a party by name or phone and shows what is still open for the parties it found.
 *
 * The count and the amounts answer two different questions, and the screen keeps them apart on purpose:
 * - «عدد الأطراف» counts the parties still displayed, after the name-or-phone search AND the role filter are both applied.
 *   A party counts even when it has nothing open on the selected side, because this screen is for finding people too, not
 *   only for chasing money.
 * - The amount lines under the count are open amounts of those same displayed parties, one line per currency and direction.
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
) {
    // Empty query and null side: null means All. Both survive a rotation.
    var query by rememberSaveable { mutableStateOf("") }
    var role by rememberSaveable { mutableStateOf<Side?>(null) }
    // Under «الكل» the add asks which side first: the bar change took away the two visible add buttons a customers list and a
    // suppliers list used to carry, and this restores the choice without adding a control to the person form.
    var choosingSide by remember { mutableStateOf(false) }

    val rows = remember(snap, query, role) { searchRows(snap, query, role) }
    val totals = remember(rows) { openTotals(rows) }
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
            listOf(
                Triple("all", null, "الكل"),
                Triple("customers", Side.RECEIVABLE, "العملاء"),
                Triple("suppliers", Side.PAYABLE, "الموردون"),
            ).forEach { (id, side, label) ->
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
                .clickable { if (role == null) choosingSide = true else onAddParty(role!!) }
                .padding(horizontal = 16.dp, vertical = 6.dp),
        )
        Text(
            "عدد الأطراف: " + isolate(rows.size.toString()),
            color = colours.onSurface,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag("search_count"),
        )
        // The amounts the count is above: same displayed parties, one line per currency and direction, never summed.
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
            // The screen's own tag for its results, so a case can scroll a row into view without borrowing the old list's name.
            Modifier.fillMaxWidth().weight(1f).testTag("search_results"),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (rows.isEmpty()) {
                item {
                    // Only the sentence: adding is a permanent action at the top of this screen, not something that appears once a
                    // search finds nobody. Two add affordances on one screen would also be one too many.
                    Text(
                        S.noMatchingParties,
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
                }
            }
        }
    }
    if (choosingSide) {
        // The same two words the removed buttons used, and the form is untouched: it opens on the side picked here.
        AlertDialog(
            onDismissRequest = { choosingSide = false },
            title = { Text(if (personal) P.newPerson else S.addParty) },
            text = {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = { choosingSide = false; onAddParty(Side.RECEIVABLE) }, modifier = Modifier.testTag("search_add_customer")) {
                        Text(S.newCustomer.removePrefix("+ "))
                    }
                    TextButton(onClick = { choosingSide = false; onAddParty(Side.PAYABLE) }, modifier = Modifier.testTag("search_add_supplier")) {
                        Text(S.newSupplier.removePrefix("+ "))
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choosingSide = false }) { Text(S.back) } },
        )
    }
}

/** One open amount: a currency and a direction, in that currency's own minor units. */
private data class OpenLine(val currency: String, val side: Side, val minor: Long)

/** One party as this screen shows it: who it is, what roles it carries, and what is still open. */
private data class SearchRow(
    val id: String,
    val name: String,
    val phone: String?,
    val isCustomer: Boolean,
    val isSupplier: Boolean,
    val lines: List<OpenLine>,
)

/**
 * The parties this screen displays: role filter first, then the name-or-phone search, both applied together.
 *
 * Open amounts are read for the directions the role filter selects (both under All), because that is what the row is about
 * there: under «العملاء» the question is what customers owe, not what the shop owes them. A party with nothing open in those
 * directions still comes back, with no lines: the count rule says it counts.
 *
 * The currencies looped over are the book's enabled ones (Snapshot.currencies), the same list the two people lists read. No
 * open amount can hide behind a switched-off currency: a currency that holds ledger rows cannot be disabled
 * (LedgerRepository.disableCurrency refuses with CurrencyInUse).
 */
private fun searchRows(snap: Snapshot, query: String, role: Side?): List<SearchRow> {
    val sides = when (role) {
        Side.RECEIVABLE -> listOf(Side.RECEIVABLE)
        Side.PAYABLE -> listOf(Side.PAYABLE)
        null -> listOf(Side.RECEIVABLE, Side.PAYABLE)
    }
    return snap.parties
        .asSequence()
        .filter { it.archivedAt == null }
        .filter { role == null || (if (role == Side.RECEIVABLE) it.isCustomer else it.isSupplier) }
        .filter { PersonSearch.matches(it.name, it.phone, query) }
        .map { p ->
            val lines = ArrayList<OpenLine>(4)
            for (side in sides) {
                for (currency in snap.currencies) {
                    val open = snap.openDebts(p.id, side, currency).sumOf { it.second }
                    if (open > 0L) lines += OpenLine(currency, side, open)
                }
            }
            SearchRow(p.id, p.name, p.phone, p.isCustomer, p.isSupplier, lines)
        }
        .sortedWith(compareByDescending<SearchRow> { it.lines.isNotEmpty() }.thenBy { it.name }.thenBy { it.id })
        .toList()
}

/** The amount lines under the count: one per currency and direction, added only across the parties already displayed. */
private fun openTotals(rows: List<SearchRow>): List<OpenLine> {
    val sums = LinkedHashMap<Pair<String, Side>, Long>()
    for (row in rows) for (line in row.lines) {
        val key = line.currency to line.side
        sums[key] = (sums[key] ?: 0L) + line.minor
    }
    return sums.map { (key, value) -> OpenLine(key.first, key.second, value) }
        .filter { it.minor > 0L }
        .sortedWith(compareBy<OpenLine> { it.currency }.thenBy { it.side })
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
