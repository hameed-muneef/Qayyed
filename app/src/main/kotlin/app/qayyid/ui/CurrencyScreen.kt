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
    // Records, not a flag: the refusal names how many, and the count is the ledger's plus the cashbook's.
    val records = snap.allCurrencies.associate { c -> c.code to (snap.entries.count { it.currency == c.code } + (cashCounts[c.code] ?: 0)) }
    val codes = snap.allCurrencies.map { it.code }.distinct()
        .sortedWith(compareBy({ it != country }, { it != default }, { it != display }, { it }))
    val addable = (S.countries.map { it.third } + "USD" + "EUR").distinct().filter { it.isNotEmpty() && it !in codes }
    var adding by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.allCurrenciesWord, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HeroCard { Text(S.currenciesAbout, color = heroMuted(), fontSize = 13.sp) }
            GroupCard {
                codes.forEach { code ->
                    val on = snap.currencies.contains(code)
                    val n = records[code] ?: 0
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(S.currencyName(code), color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Text(isolate(code), color = t.textSecondary, fontSize = 12.sp)
                            }
                            Switch(
                                checked = on,
                                onCheckedChange = { want -> onToggle(code, want) },
                                colors = androidx.compose.material3.SwitchDefaults.colors(
                                    checkedTrackColor = t.teal, checkedThumbColor = t.onTeal,
                                    uncheckedTrackColor = t.border, uncheckedThumbColor = t.textSecondary, uncheckedBorderColor = t.textSecondary,
                                ),
                                modifier = Modifier.testTag("cur_switch_$code"),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (code == country) Mark(S.currencyCountryMark, "cur_mark_country_$code")
                            if (code == default) Mark(S.defaultCurrencyWord, "cur_mark_default_$code")
                            if (code == display) Mark(S.baseTitle, "cur_mark_display_$code")
                            if (!on) Mark(S.currencyStopped, "cur_mark_off_$code")
                            if (n > 0) Mark(if (n == 1) S.currencyInUseMark + " 1" else S.currencyInUseMark + " " + isolate(n.toString()), "cur_mark_used_$code")
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                SoftButton(S.currencyAddTitle, "currency_add", Modifier.fillMaxWidth(), enabled = addable.isNotEmpty()) { adding = true }
            }
            SectionTitle(S.defaultCurrencyWord)
            GroupCard {
                Text(S.defaultCurrencyNote, color = t.textSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    codes.forEach { code ->
                        FilterChip(default == code, { if (code != default) onSetDefault(code) }, label = { Text(S.currencyName(code)) },
                            shape = RoundedCornerShape(12.dp), colors = qChipColors(), border = qChipBorder(default == code),
                            modifier = Modifier.testTag("default_$code"))
                    }
                }
            }
        }
    }
    if (adding) {
        QayyidDialog(
            onDismiss = { adding = false }, title = S.currencyAddTitle,
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (addable.isEmpty()) Text(S.currencyNoneToAdd, fontSize = 14.sp)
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
    refusal?.let { err ->
        QayyidDialog(
            onDismiss = onDismissRefusal, title = S.allCurrenciesWord,
            content = {
                Text(
                    when (err) {
                        is LedgerError.CurrencyInUse -> S.currencyInUseMsg(err.records)
                        LedgerError.CurrencyIsCountry -> S.currencyCountryMsg
                        LedgerError.CurrencyIsDefault -> S.currencyDefaultMsg
                        LedgerError.CurrencyIsDisplay -> S.currencyDisplayMsg
                        LedgerError.CurrencyNeedsPro -> S.proText
                        else -> S.errGeneric
                    },
                    modifier = Modifier.testTag("cur_refusal"),
                )
            },
            confirmButton = { TextButton(onClick = onDismissRefusal, modifier = Modifier.testTag("cur_refusal_ok")) { Text(S.ok) } },
            dismissButton = {},
        )
    }
}

/** A small label under a currency row. */
@Composable
private fun Mark(text: String, tag: String) {
    val t = LocalTokens.current
    Text(text, color = t.textSecondary, fontSize = 11.sp, modifier = Modifier
        .background(t.lavTint, RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 2.dp).testTag(tag))
}
