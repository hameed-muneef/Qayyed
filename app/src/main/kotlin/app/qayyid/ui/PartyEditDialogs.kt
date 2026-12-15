package app.qayyid.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.qayyid.P
import app.qayyid.S

/**
 * Editing and deleting a customer (or a person, in the personal book): the two controls the repository has carried since it was
 * written - `LedgerRepository.editParty` and `LedgerRepository.deleteParty`, both audited with the old value, the new value and the
 * merchant's reason - and that no screen offered. The ledger screen said so in its own words: nothing called `Store.deleteParty`,
 * so the archive refusal could not be read either ([archiveRefusalText], dead code until now).
 *
 * What the two dialogs decide here is only the form: what may be saved, and what exactly is written. The rules behind them are
 * the repository's (a blank or too-long name, an archived party that still shows money), so nothing on this screen can save
 * something the book would refuse, and a refusal that does come back is shown by the caller.
 */

/** What an edit writes: the name as trimmed text, the phone as typed or null when the field was cleared, and the reason. */
internal class PartyEditPayload(val name: String, val phone: String?, val reason: String?)

/**
 * The payload of the edit form. Trimming is the form's job, not the book's: the repository trims too, but a phone cleared to
 * spaces has to become null here or the edit would store an empty phone as a phone number, and a reason of spaces would be
 * written into the edit log as a reason.
 */
internal fun partyEditPayload(name: String, phone: String, reason: String): PartyEditPayload =
    PartyEditPayload(name.trim(), phone.trim().ifEmpty { null }, reason.trim().ifEmpty { null })

/**
 * Whether the form may be saved. A name is required and a blank one is refused here rather than by the book, so the merchant
 * reads it under the field he left empty; every other rule (too long, control characters) belongs to the repository, which
 * answers it with its own line instead of a second rule invented on this screen.
 */
internal fun partyEditCanSave(name: String): Boolean = name.trim().isNotEmpty()

/**
 * Whether the delete may be confirmed. A party with money on either side is refused by the repository, and [refusal] carries
 * the sentence naming what is still open; the button stays disabled rather than sending a write the book will refuse.
 */
internal fun deleteConfirmEnabled(refusal: String?): Boolean = refusal == null

/** The edit form: name, phone, and the reason the edit log will show. */
@Composable
fun PartyEditDialog(
    initialName: String,
    initialPhone: String?,
    onDismiss: () -> Unit,
    onSave: (name: String, phone: String?, reason: String?) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var phone by rememberSaveable { mutableStateOf(initialPhone.orEmpty()) }
    var reason by rememberSaveable { mutableStateOf("") }
    var nameBad by rememberSaveable { mutableStateOf(false) }
    QayyidDialog(
        onDismiss = onDismiss,
        title = if (isPersonalBook()) P.personEdit else S.customerEdit,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    name,
                    { name = it.take(app.qayyid.domain.ShopName.PARTY_MAX); nameBad = false },
                    label = { Text(S.name) },
                    isError = nameBad,
                    supportingText = { if (nameBad) Text(S.required) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("party_edit_name"),
                )
                OutlinedTextField(
                    phone,
                    { phone = it },
                    label = { Text(S.phone) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("party_edit_phone"),
                )
                // The reason is optional and goes into the edit log beside the old and the new value: the log is where he reads
                // back why a name or a number changed.
                OutlinedTextField(
                    reason,
                    { reason = it },
                    label = { Text(S.editLogReason) },
                    placeholder = { Text(S.editLogReasonHint) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("party_edit_reason"),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = partyEditCanSave(name),
                onClick = { if (partyEditCanSave(name)) { val p = partyEditPayload(name, phone, reason); onSave(p.name, p.phone, p.reason) } else nameBad = true },
                modifier = Modifier.testTag("party_edit_save"),
            ) { Text(S.save) }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("party_edit_cancel")) { Text(S.back) } },
    )
}

/**
 * The delete form. Deleting here is archiving: his entries, allocations and every historical report keep him, and he leaves the
 * lists. The sentence saying so is the owner's own ([S.customerDeleteWarn]); when [refusal] is not null the money still open is
 * named instead ([archiveRefusalText]) and the confirm button is disabled.
 */
@Composable
fun PartyDeleteDialog(
    partyName: String,
    refusal: String?,
    onDismiss: () -> Unit,
    onConfirm: (reason: String?) -> Unit,
) {
    var reason by rememberSaveable { mutableStateOf("") }
    QayyidDialog(
        onDismiss = onDismiss,
        title = if (isPersonalBook()) P.personDelete else S.customerDelete,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(partyName, modifier = Modifier.testTag("party_delete_name"))
                if (refusal != null) {
                    Text(refusal, modifier = Modifier.testTag("party_delete_refusal"))
                } else {
                    Text(if (isPersonalBook()) P.personDeleteWarn else S.customerDeleteWarn, modifier = Modifier.testTag("party_delete_warn"))
                    OutlinedTextField(
                        reason,
                        { reason = it },
                        label = { Text(S.editLogReason) },
                        placeholder = { Text(S.editLogReasonHint) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("party_delete_reason"),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = deleteConfirmEnabled(refusal),
                onClick = { if (deleteConfirmEnabled(refusal)) onConfirm(reason.trim().ifEmpty { null }) },
                modifier = Modifier.testTag("party_delete_confirm"),
            ) { Text(S.save) }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("party_delete_cancel")) { Text(S.back) } },
    )
}
