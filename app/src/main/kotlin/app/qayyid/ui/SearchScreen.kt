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
import app.qayyid.data.Snapshot
import app.qayyid.domain.Side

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

    val rows = remember(snap, query, role) { searchRows(snap, query, role) }
    val totals = remember(rows) { openTotals(rows) }
    val colours = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize().testTag("search_screen")) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("بحث بالاسم أو الرقم", maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                        directionWord(line.side) + " · " + amountToken(line.minor, exponentOf(snap, line.currency), line.currency),
                        color = colours.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                }
            }
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (rows.isEmpty()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("لا توجد نتائج مطابقة للفلتر الحالي", color = colours.onSurfaceVariant, fontSize = 14.sp)
                        // The add action is the reason this screen takes onAddParty: it is shown exactly when the search found
                        // nobody, which is when a merchant wants to add the person he just typed. The side it passes is the
                        // selected filter's side, and the receivable side under All.
                        Text(
                            if (personal) "إضافة شخص" else "إضافة طرف",
                            color = colours.primary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clickable { onAddParty(role ?: Side.RECEIVABLE) }
                                .padding(vertical = 6.dp),
                        )
                    }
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
                            directionWord(line.side) + " · " + amountToken(line.minor, exponentOf(snap, line.currency), line.currency),
                            color = colours.onSurface,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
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
        .filter { matches(it.name, it.phone, query) }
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

/** The currency's own number of decimals, from the book's currency rows; two when the book has no row for it. */
private fun exponentOf(snap: Snapshot, currency: String): Int =
    snap.allCurrencies.firstOrNull { it.code == currency }?.minorExponent ?: 2

/**
 * Minor units as text in the currency's own decimals, grouped thousands, a fraction only when it is real: the app's own
 * amount shape (domain amountText), repeated here because this file is delivered standalone and may import only Snapshot
 * and Side. Callers wrap it with the currency code in [amountToken], which keeps the pair left-to-right in an Arabic line.
 */
private fun moneyText(minor: Long, exponent: Int): String {
    var scale = 1L
    repeat(exponent.coerceIn(0, 3)) { scale *= 10L }
    val negative = minor < 0
    val whole = if (negative) -(minor / scale) else minor / scale
    val fraction = if (negative) -(minor % scale) else minor % scale
    val body = whole.toString().reversed().chunked(3).joinToString(",").reversed()
    val digits = exponent.coerceIn(0, 3)
    val tail = if (fraction == 0L) "" else "." + fraction.toString().padStart(digits, '0')
    return (if (negative) "-" else "") + body + tail
}

/** An amount and its currency code as one left-to-right island, so neither drifts inside an Arabic line. */
private fun amountToken(minor: Long, exponent: Int, currency: String): String =
    isolate(moneyText(minor, exponent) + " " + currency)

private fun isolate(text: String): String = "\u2066" + text + "\u2069"

/**
 * The name-or-phone search, by the app's own rule (domain PersonSearch): Arabic shapes normalised (diacritics and tatweel
 * dropped, أ إ آ ٱ = ا, ى = ي, ة = ه, Arabic-Indic digits = Latin, spaces dropped), the query matched inside the name, or
 * its digits inside the phone's digits when the query is only digits and phone punctuation.
 */
private fun matches(name: String, phone: String?, query: String): Boolean {
    val q = normalise(query)
    if (q.isEmpty()) return true
    if (normalise(name).contains(q)) return true
    val digits = q.filter { it in '0'..'9' }
    val onlyDigits = q.all { it in '0'..'9' || it == '+' || it == '-' }
    return onlyDigits && digits.isNotEmpty() && phone != null && normalise(phone).filter { it in '0'..'9' }.contains(digits)
}

private fun normalise(text: String): String {
    val out = StringBuilder()
    for (ch in text) {
        val mapped: Char? = when (ch) {
            in '\u064B'..'\u0652', '\u0640', '\u0670', ' ', '\u00A0' -> null
            'أ', 'إ', 'آ', 'ٱ' -> 'ا'
            'ى' -> 'ي'
            'ة' -> 'ه'
            in '٠'..'٩' -> '0' + (ch - '٠')
            in '۰'..'۹' -> '0' + (ch - '۰')
            else -> ch.lowercaseChar()
        }
        if (mapped != null) out.append(mapped)
    }
    return out.toString()
}
