package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.S
import app.qayyid.data.Snapshot
import app.qayyid.domain.LedgerError

/**
 * Which currencies the book uses, what new entries start in, and which may be switched off.
 *
 * The screen never decides: it asks, and the write path answers with a typed refusal (the repository holds the guard, so
 * the same rule applies to any other caller). A refusal is shown with the count it is about, because "you cannot" without
 * a number reads like a bug.
 */
@Composable
fun CurrenciesScreen(
    snap: Snapshot,
    cashCounts: Map<String, Int>,
    refusal: LedgerError?,
    onDismissRefusal: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onAdd: (String) -> Unit,
    onSetDefault: (String) -> Unit,
    onBack: () -> Unit,
) {
    val t = LocalTokens.current
    val country = snap.countryCurrencyCode
    val display = snap.displayBase
    val default = snap.business?.defaultCurrency?.ifEmpty { country }.orEmpty()
    // Records, ledger plus cashbook: a currency holding either is never switched off.
    val records = snap.allCurrencies.associate { c -> c.code to (snap.entries.count { it.currency == c.code } + (cashCounts[c.code] ?: 0)) }
    // What this screen manages: the currencies the book holds, the ones that still carry records, and the three it cannot switch off. It
    // listed the whole catalog, which made enabling a currency an accident of scrolling rather than the visible action «إضافة عملة» is
    // (Fateh's review and audit round 2, 17 Dec 2026).
    // Only codes the book actually holds, plus any that still carry records. The country and default currencies are not added on their own:
    // when the book does not hold one, adding it here would show it as a managed row and in the add list at the same time (audit, 17 Dec 2026).
    val managed = (snap.currencies + records.filter { it.value > 0 }.keys).filter { it.isNotEmpty() }.distinct()
    // In the shared order, not a second one built here.
    val codes = currencyOrder(managed, snap.currencyUsage)
    // Nothing is gated and no purchase wording appears here: every currency the table knows can be added to any book, with
    // or without a token (owner, 11 Dec 2026; the D-11 split is not enforced until the 300-entry counter is built).
    // What he is offered is the curated list, not every code the table knows: every Arab currency and the ones he named
    // (Currencies.pickable). The table itself stays whole, so a currency that arrives by backup or import still stores and
    // displays; it just is not offered here. The merchant's own currencies are already on the screen above.
    // In the shared order, not a second one built here: offeredFor gives the one order every picker uses, and intersecting it with
    // [Currencies.pickable] keeps what is offered the curated list rather than every code the table knows (audit, 17 Dec 2026).
    // The catalog minus what the book already has. It used to subtract the full catalog from the full catalog, which made the list empty
    // and left «إضافة عملة» disabled on every book (Fateh's review, 17 Dec 2026).
    val addable = app.qayyid.domain.Currencies.pickable.filter { it !in snap.currencies }
    var adding by remember { mutableStateOf(false) }
    var pendingOff by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.currenciesTitle, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GroupCard {
                codes.forEach { code ->
                    val on = snap.currencies.contains(code)
                    val n = records[code] ?: 0
                    // The country currency, the default and the display currency are not switched off at all, and the row
                    // says why in the owner's words: display first, then default, then country when two apply.
                    val lockedReason = when {
                        code == display -> S.currencyLockedDisplay
                        code == default -> S.currencyLockedDefault
                        code == country -> S.currencyLockedCountry
                        else -> null
                    }
                    val locked = lockedReason != null
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(S.currencyName(code), color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Text(isolate(code), color = t.textSecondary, fontSize = 12.sp)
                            }
                            if (locked) Text("🔒", fontSize = 15.sp, modifier = Modifier.testTag("cur_lock_$code"))
                            Switch(
                                checked = on,
                                enabled = !locked,
                                onCheckedChange = { want ->
                                    // Off a currency that holds records: the write path refuses and the reason is shown.
                                    if (!want && n > 0) onToggle(code, false) else if (!want) pendingOff = code else onToggle(code, true)
                                },
                                colors = androidx.compose.material3.SwitchDefaults.colors(
                                    checkedTrackColor = t.teal, checkedThumbColor = t.onTeal,
                                    uncheckedTrackColor = t.border, uncheckedThumbColor = t.textSecondary, uncheckedBorderColor = t.textSecondary,
                                ),
                                modifier = Modifier.testTag("cur_switch_$code"),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (code == default) Mark(S.currencyDefaultMark, "cur_mark_default_$code")
                            if (code == display) Mark(S.displayCurrencyTitle, "cur_mark_display_$code")
                        }
                        lockedReason?.let { Text(it, color = t.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("cur_locked_$code")) }
                    }
                }
                Spacer(Modifier.height(4.dp))
                SoftButton(S.currencyAddTitle, "currency_add", Modifier.fillMaxWidth(), enabled = addable.isNotEmpty()) { adding = true }
            }
            SectionTitle(S.currencyDefaultMark)
            GroupCard {
                // The default currency is chosen among the ones the book holds, plus whatever the default already is. Offering the whole
                // catalog here inserted and enabled the picked code on the side, which is a side effect nobody asked for: a currency he wants
                // to use is added with «إضافة عملة» first, where adding is the visible action (Fateh's review, 17 Dec 2026).
                val defaultChoices = (listOf(default) + currencyOrder(snap.currencies, snap.currencyUsage)).filter { it.isNotEmpty() }.distinct()
                CurrencyDropdown(
                    codes = defaultChoices,
                    selected = default,
                    // Only when the value actually changes: re-picking the currency that is already the default would call
                    // setDefaultCurrency, which writes a currency.default audit row for a choice that changed nothing. This is
                    // the one surface that needs the comparison - the others want the event on a re-pick. FxScreens keeps the
                    // same guard on its display dropdown.
                    onSelect = { if (it != default) onSetDefault(it) },
                    fieldTag = "default_field",
                    itemTag = { "default_$it" },
                    fillWidth = true,
                )
            }
        }
    }
    if (adding) {
        QayyidDialog(
            onDismiss = { adding = false }, title = S.currencyAddTitle,
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    addable.forEach { code ->
                        Row(Modifier.fillMaxWidth().background(t.surface, RoundedCornerShape(14.dp)).clickable { onAdd(code); adding = false }
                            .padding(12.dp).testTag("cur_add_$code")) {
                            Text(S.currencyName(code) + "  " + isolate(code), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
            // A tap on a currency is the choice; the dialog closes on it.
            confirmButton = {},
            dismissButton = { TextButton({ adding = false }, modifier = Modifier.testTag("cur_add_cancel")) { Text(S.back) } },
        )
    }
    pendingOff?.let { code ->
        QayyidDialog(
            onDismiss = { pendingOff = null }, title = S.currencyDisable, content = { Text(S.currencyName(code)) },
            confirmButton = {
                TextButton(onClick = { onToggle(code, false); pendingOff = null }, modifier = Modifier.testTag("cur_off_confirm")) { Text(S.currencyDisable) }
            },
            dismissButton = { TextButton({ pendingOff = null }, modifier = Modifier.testTag("cur_off_cancel")) { Text(S.back) } },
        )
    }
    // Every refusal on this path is shown, and each one gets the ledger's own line for it (S.errLine), so a toggle that did
    // not change is never silent and never reads as a failure a retry would clear.
    currencyRefusalText(refusal)?.let { text ->
        QayyidDialog(
            onDismiss = onDismissRefusal, title = S.currenciesTitle,
            content = { Text(text, modifier = Modifier.testTag("cur_refusal")) },
            confirmButton = { TextButton(onClick = onDismissRefusal, modifier = Modifier.testTag("cur_refusal_ok")) { Text(S.ok) } },
            dismissButton = {},
        )
    }
}

/** The line for a refused currency change, or null when nothing was refused. */
fun currencyRefusalText(refusal: LedgerError?): String? = refusal?.let { S.errLine(it) }

/** A small label under a currency row. */
@Composable
private fun Mark(text: String, tag: String) {
    val t = LocalTokens.current
    Text(text, color = t.textSecondary, fontSize = 11.sp, modifier = Modifier
        .background(t.lavTint, RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 2.dp).testTag(tag))
}
