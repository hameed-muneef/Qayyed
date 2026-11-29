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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.QayyidApp
import app.qayyid.S
import app.qayyid.data.Snapshot
import app.qayyid.domain.FxEstimate
import app.qayyid.domain.Side

fun countryCurrency(snap: Snapshot): String =
    S.countries.firstOrNull { it.first == snap.business?.country }?.third ?: snap.currencies.firstOrNull() ?: ""

/** The picked base when it is still a valid choice, else the country currency. */
fun baseCurrency(snap: Snapshot, prefs: app.qayyid.data.Prefs): String {
    val country = countryCurrency(snap)
    val chosen = app.qayyid.domain.BaseCurrency.effective(prefs.chosenBase, country)
    return app.qayyid.domain.BaseCurrency.validate(chosen, snap.activeCurrencies(), country) ?: country
}

/** Home card: estimated totals in the base currency. Display only. Currencies without a rate are left out and named. */
@Composable
fun EstimateCard(snap: Snapshot, curs: List<String>, rec: List<Pair<String, Long>>, pay: List<Pair<String, Long>>) {
    val t = LocalTokens.current
    val prefs = (LocalContext.current.applicationContext as QayyidApp).prefs
    // The real base, even when no balance is held in it (the total is then built from the others' rates). Rates set against another base read as missing.
    val base = baseCurrency(snap, prefs)
    val rates = curs.filter { it != base }.mapNotNull { c -> prefs.fxRate(c, base)?.let { c to it } }.toMap()
    val r = FxEstimate.total(base, rec, rates)
    val p = FxEstimate.total(base, pay, rates)
    val missing = (r.missing + p.missing + curs.filter { it != base && it !in rates }).distinct()
    Column(Modifier.fillMaxWidth().testTag("card_estimate").background(t.surface, RoundedCornerShape(14.dp)).border(1.dp, t.border, RoundedCornerShape(14.dp)).padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(S.estTotal, color = t.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(S.currencyName(base), color = t.textSecondary, fontSize = 11.sp)
        }
        Text(S.estNote, color = t.textSecondary, fontSize = 10.sp)
        Spacer(Modifier.height(6.dp))
        listOf(Triple(S.totalCustomerDebt, r.totalMinor, t.teal), Triple(S.totalSupplierDebt, p.totalMinor, t.rust), Triple(S.netLabel, r.totalMinor - p.totalMinor, t.text)).forEachIndexed { i, (l, v, c) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(l, color = t.textSecondary, fontSize = 12.sp)
                Text(formatMinor(v), color = c, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, modifier = Modifier.testTag("est_$i"))
            }
        }
        if (missing.isNotEmpty()) Text(S.estMissing + " " + missing.joinToString("، ") { S.currencyName(it) } + " · " + S.estSetRate, color = t.amber, fontSize = 11.sp,
            modifier = Modifier.padding(top = 4.dp).testTag("est_missing"))
    }
}

@Composable
fun RatesScreen(app: QayyidApp, snap: Snapshot, onBack: () -> Unit) {
    val t = LocalTokens.current
    val base = baseCurrency(snap, app.prefs)
    val curs = snap.activeCurrencies().filter { it != base }
    var tick by remember { mutableStateOf(0) }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.ratesTitle, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(S.rateAbout, color = t.textSecondary, fontSize = 12.sp)
            if (snap.activeCurrencies().size < 2) Text(S.rateOnlyOne, color = t.text, fontSize = 14.sp, modifier = Modifier.testTag("rates_only_one"))
            curs.forEach { c ->
                key(c, tick) { RateRow(app, c, base) { tick++ } }
            }
        }
    }
}

@Composable
private fun RateRow(app: QayyidApp, cur: String, base: String, onSaved: () -> Unit) {
    val t = LocalTokens.current
    val saved = app.prefs.fxRate(cur, base)
    var text by remember { mutableStateOf(saved?.let { fmt(it) } ?: "") }
    var err by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(t.surface, RoundedCornerShape(14.dp)).border(1.dp, t.border, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(S.rateLabel(cur, base), color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(text, { text = it; err = false }, singleLine = true, isError = err,
            supportingText = { if (err) Text(S.rateInvalid) }, modifier = Modifier.fillMaxWidth().testTag("rate_$cur"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(S.rateSetOn + ": " + (app.prefs.fxDate(cur)?.let { isolate(it) } ?: S.rateNone), color = t.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("rate_date_$cur"))
            SoftButton(S.rateSave, "rate_save_$cur") {
                val v = FxEstimate.parseRate(text.replace('٫', '.').replace(',', '.'))
                if (v == null) err = true else { app.prefs.setFx(cur, v, java.time.LocalDate.now().toString(), base); onSaved() }
            }
        }
    }
}

/** Scaled 10^6 integer back to text without floating point: 500_000_000 -> "500", 3_750_000 -> "3.75". */
private fun fmt(scaled: Long): String {
    val whole = scaled / FxEstimate.SCALE
    val frac = (scaled % FxEstimate.SCALE).toString().padStart(6, '0').trimEnd('0')
    return if (frac.isEmpty()) "$whole" else "$whole.$frac"
}
