package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.P
import app.qayyid.S
import app.qayyid.data.Store

/**
 * The edit log: every change the app recorded, newest first, with the old value, the new value and the merchant's
 * reason when he gave one. Read-only, and nothing here can change or delete a row: the log is the audit chain, and
 * the screen only shows what the repository wrote.
 *
 * Wording is provisional (see the marked block in Strings.kt) and pending the owner's approval.
 */
@Composable
fun EditLogScreen(load: suspend () -> List<Store.AuditRow>, onBack: () -> Unit) {
    val personal = isPersonalBook()
    var rows by remember { mutableStateOf<List<Store.AuditRow>?>(null) }
    LaunchedEffect(Unit) { rows = runCatching { load() }.getOrDefault(emptyList()) }
    Column(Modifier.fillMaxSize()) {
        TopBar(S.editLogTitle, onBack)
        val list = rows
        when {
            list == null -> {}
            list.isEmpty() -> Text(S.editLogEmpty, modifier = Modifier.padding(16.dp), fontSize = 14.sp)
            else -> LazyColumn(
                Modifier.fillMaxWidth().weight(1f).testTag("edit_log_list"),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 8.dp, 16.dp, 88.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(list) { r ->
                    Column(
                        Modifier.fillMaxWidth().background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(r.subject, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(isolate(dateTimeText(r.at)) + " · " + actionLabel(r.action, personal), fontSize = 12.sp, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
                        val before = field(r.before)
                        val after = field(r.after)
                        if (before != null || after != null)
                            Text(S.editLogBefore + ": " + (before ?: "—") + "  →  " + S.editLogAfter + ": " + (after ?: "—"), fontSize = 13.sp)
                        r.reason?.let { Text(S.editLogReason + ": " + it, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                    }
                }
            }
        }
    }
}

/** Stored amounts are minor units and stored rates are scaled by a million: both are shown as the merchant reads them. */
private val moneyKeys = setOf("amount", "amount_minor", "placed", "available")

/** The currency a stored record names, or blank when it names none. */
private fun currencyIn(json: String): String =
    Regex("\"currency\"\\s*:\\s*\"([^\"]*)\"").find(json)?.groupValues?.get(1).orEmpty()

/** A stored rate is scaled by a million: shown as a plain decimal, never as the scaled integer. */
internal fun rateText(scaled: Long): String {
    val whole = scaled / 1_000_000L
    val frac = (scaled % 1_000_000L).toString().padStart(6, '0').trimEnd('0')
    return if (frac.isEmpty()) whole.toString() else whole.toString() + "." + frac
}

/** The one value a person recognises in the stored JSON, so the screen shows "Salem" and not a whole record. */
internal fun field(json: String?): String? {
    if (json == null) return null
    val m = Regex("\"(name|country|code|default_currency|fx_base|enabled|archived_at|scaled_rate|rate_date|amount_minor|amount|placed|available|entry_date|purpose)\"\\s*:\\s*(\"([^\"]*)\"|([^,}]+))").find(json) ?: return json.take(60)
    val key = m.groupValues[1]
    val quoted = m.groupValues[3]
    val raw = (if (quoted.isNotEmpty()) quoted else m.groupValues[4]).trim().trim('"')
    // A figure the merchant typed is never shown as a bare count of minor units. The decimals are the currency's own, read
    // from the record when it names one: an entry written before this key existed was written by a build whose only rule
    // was hundredths, which is what an unnamed currency falls back to.
    // With its currency on the figure: this is the screen where a change to an amount is checked, and a bare "5,000 → 6,000"
    // says nothing about which money moved.
    if (key in moneyKeys) raw.toLongOrNull()?.let {
        val cur = currencyIn(json)
        // With its currency when the record names one, and alone when it does not: an empty label left "1,200 " with a trailing
        // space and no currency, which reads as a figure whose currency was lost rather than one that never had any.
        return if (cur.isBlank()) formatMinor(it, cur) else formatMoney(it, cur)
    }
    if (key == "scaled_rate") raw.toLongOrNull()?.let { return rateText(it) }
    return raw
}

/**
 * A short human label per recorded action; an unknown action shows as it was written rather than as a guess, so a new one
 * is visible on the screen instead of quietly reading like the others.
 */
internal fun actionLabel(action: String, personal: Boolean): String = when (action) {
    "party.edit" -> if (personal) P.personEdit else S.customerEdit
    "party.delete" -> if (personal) P.personDelete else S.customerDelete
    "party.create" -> if (personal) P.newPersonTitle else S.newCustomer
    "party.reactivate" -> S.logPartyReactivate
    // A role granted to an existing person (a customer who also becomes a supplier): the repository writes this action, and the log
    // showed it as its own id until now.
    "party.role" -> S.logPartyRole
    "entry.create" -> S.logEntryCreate
    "entry.note.edit" -> S.logEntryNote
    "entry.date.edit" -> S.logEntryDate
    "allocation.create" -> S.logAllocationCreate
    "allocation.void" -> S.logAllocationVoid
    "wallet.collect" -> S.logWalletCollect
    // Legacy hard-delete audit rows remain readable; current manual cash changes are soft cancellations.
    "cashbook.delete" -> S.cashbookDeleteAction
    "cashbook.cancel" -> S.cashbookCancelAction
    "cashbook.add" -> S.cashbookAddAction
    "cashbook.close" -> S.cashClosingSave
    "cashbook.close.correct" -> S.cashClosingCorrect
    "fx.rate" -> S.ratesTitle
    "fx.rate.remove" -> S.logFxRateRemove
    "fx.base" -> S.logFxBase
    "fx.import" -> S.logFxImport
    "currency.enable" -> S.logCurrencyEnable
    "currency.disable" -> S.currencyDisable
    "currency.default" -> S.logCurrencyDefault
    "business.create" -> S.logBusinessCreate
    "business.name.change" -> S.shopNameEdit
    "business.country.change" -> S.countryChange
    "box.import" -> S.logBoxImport
    "backup.restore" -> S.logBackupRestore
    else -> action
}
